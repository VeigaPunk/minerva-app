package com.minervaapk;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.minervaapk.data.CatalogRepository;
import com.minervaapk.data.Category;
import com.minervaapk.data.SearchCallback;
import com.minervaapk.data.Work;
import com.minervaapk.download.DownloadDispatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Single screen: pick Books or Papers, search, download. Views are built in code. */
public final class MainActivity extends Activity {

    private static final String KEY_QUERY = "minerva.query";
    private static final String KEY_CATEGORY = "minerva.category";
    private static final String KEY_STATE = "minerva.state";
    private static final String KEY_SUBMITTED = "minerva.submitted";
    private static final String KEY_ERROR = "minerva.error";
    private static final String KEY_IDS = "minerva.ids";
    private static final String KEY_TITLES = "minerva.titles";
    private static final String KEY_CREATORS = "minerva.creators";
    private static final String KEY_DETAILS = "minerva.details";
    private static final String KEY_URLS = "minerva.urls";
    private static final String KEY_EXTENSIONS = "minerva.extensions";
    private static final String KEY_SCROLL_POSITION = "minerva.scroll.position";
    private static final String KEY_SCROLL_OFFSET = "minerva.scroll.offset";

    /** Loading text waits this long before fading in, so fast answers never flash a spinner. */
    private static final long LOADING_REVEAL_DELAY_MS = 180L;
    private static final long STATE_FADE_MS = 160L;
    /** Below this window height (phone landscape, split screen) the state panel drops the owl. */
    private static final int COMPACT_HEIGHT_DP = 480;

    private enum ScreenState { WELCOME, LOADING, RESULTS, EMPTY, ERROR }

    private final ArrayList<Work> works = new ArrayList<>();

    private CatalogRepository repository;
    private DownloadDispatcher downloads;
    private WorkAdapter adapter;
    private Toast toast;

    private Category category = Category.BOOKS;
    private ScreenState state = ScreenState.WELCOME;
    private String submittedQuery = "";
    private String errorMessage = "";
    /** Bumped on every new search or cancel; callbacks carrying an older value are dropped. */
    private int searchGeneration;
    private boolean compactHeight;

    private View root;
    private EditText queryField;
    private TextView booksSegment;
    private TextView papersSegment;
    private TextView helperText;
    private boolean helperShowsError;
    private ListView resultsList;
    private TextView resultsCount;
    private ScrollView stateScroll;
    private LinearLayout stateColumn;
    private View owlDisc;
    private ProgressBar spinner;
    private TextView stateTitle;
    private TextView stateBody;
    private TextView stateHint;
    private Button retryButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repository = new CatalogRepository();
        downloads = new DownloadDispatcher(getApplicationContext());
        adapter = new WorkAdapter();
        compactHeight = getResources().getConfiguration().screenHeightDp < COMPACT_HEIGHT_DP;

        setContentView(buildScreen());
        enableEdgeToEdge();
        restore(savedInstanceState);
        queryField.addTextChangedListener(new QueryWatcher());
        // Keep the field unfocused on launch so the screen opens calm, without a cursor ring.
        root.requestFocus();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_QUERY, queryField.getText().toString());
        outState.putString(KEY_CATEGORY, category.name());
        outState.putString(KEY_STATE, state.name());
        outState.putString(KEY_SUBMITTED, submittedQuery);
        outState.putString(KEY_ERROR, errorMessage);
        if (state != ScreenState.RESULTS) {
            return;
        }
        int size = works.size();
        ArrayList<String> ids = new ArrayList<>(size);
        ArrayList<String> titles = new ArrayList<>(size);
        ArrayList<String> creators = new ArrayList<>(size);
        ArrayList<String> details = new ArrayList<>(size);
        ArrayList<String> urls = new ArrayList<>(size);
        ArrayList<String> extensions = new ArrayList<>(size);
        for (Work work : works) {
            ids.add(work.getId());
            titles.add(work.getTitle());
            creators.add(work.getCreator());
            details.add(work.getDetail());
            urls.add(work.getDownloadUrl());
            extensions.add(work.getExtension());
        }
        outState.putStringArrayList(KEY_IDS, ids);
        outState.putStringArrayList(KEY_TITLES, titles);
        outState.putStringArrayList(KEY_CREATORS, creators);
        outState.putStringArrayList(KEY_DETAILS, details);
        outState.putStringArrayList(KEY_URLS, urls);
        outState.putStringArrayList(KEY_EXTENSIONS, extensions);
        outState.putInt(KEY_SCROLL_POSITION, resultsList.getFirstVisiblePosition());
        View first = resultsList.getChildAt(0);
        outState.putInt(KEY_SCROLL_OFFSET, first == null ? 0 : first.getTop() - resultsList.getPaddingTop());
    }

    @Override
    protected void onDestroy() {
        searchGeneration++;
        repository.cancelPendingSearch();
        repository.getSearchExecutor().shutdownNow();
        if (toast != null) {
            toast.cancel();
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------- search flow

    private void submitSearch() {
        String query = queryField.getText().toString().trim();
        hideKeyboard();
        if (query.isEmpty()) {
            showHelper(true);
            return;
        }
        startSearch(query);
    }

    private void startSearch(String query) {
        final int generation = ++searchGeneration;
        repository.cancelPendingSearch();
        submittedQuery = query;
        errorMessage = "";
        works.clear();
        adapter.notifyDataSetChanged();
        render(ScreenState.LOADING);
        repository.search(category, query, new SearchCallback() {
            @Override
            public void onSuccess(List<Work> result) {
                // Copy on the worker thread; the UI list is only touched on the main thread.
                final ArrayList<Work> copy = new ArrayList<>();
                if (result != null) {
                    for (Work work : result) {
                        if (work != null) {
                            copy.add(work);
                        }
                    }
                }
                runOnUiThread(() -> showResults(generation, copy));
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> showError(generation, message));
            }
        });
    }

    private void cancelSearch() {
        searchGeneration++;
        repository.cancelPendingSearch();
    }

    private boolean isStale(int generation) {
        return generation != searchGeneration || isFinishing() || isDestroyed();
    }

    private void showResults(int generation, ArrayList<Work> result) {
        if (isStale(generation)) {
            return;
        }
        works.clear();
        works.addAll(result);
        adapter.notifyDataSetChanged();
        resultsList.setSelection(0);
        render(works.isEmpty() ? ScreenState.EMPTY : ScreenState.RESULTS);
    }

    private void showError(int generation, String message) {
        if (isStale(generation)) {
            return;
        }
        errorMessage = message == null ? "" : message.trim();
        render(ScreenState.ERROR);
    }

    private void selectCategory(Category next) {
        if (next == category) {
            return;
        }
        category = next;
        updateCategoryViews();
        String query = queryField.getText().toString().trim();
        if (query.isEmpty()) {
            query = submittedQuery;
        }
        if (state == ScreenState.WELCOME || query.isEmpty()) {
            resetToWelcome();
        } else {
            startSearch(query);
        }
    }

    private void resetToWelcome() {
        cancelSearch();
        submittedQuery = "";
        errorMessage = "";
        works.clear();
        adapter.notifyDataSetChanged();
        render(ScreenState.WELCOME);
    }

    private void download(Work work) {
        int message;
        boolean failed = true;
        try {
            long id = downloads.enqueue(work);
            if (id >= 0) {
                message = R.string.download_started;
                failed = false;
            } else {
                message = R.string.download_unavailable;
            }
        } catch (IllegalArgumentException e) {
            // Bad file/URL for this result, or (on some devices) a disabled download provider.
            message = R.string.download_unsupported;
        } catch (RuntimeException e) {
            // Missing download service, unavailable shared storage, or a provider refusal.
            message = R.string.download_unavailable;
        }
        if (toast != null) {
            toast.cancel();
        }
        toast = Toast.makeText(this, message, failed ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        toast.show();
    }

    // ---------------------------------------------------------------- state rendering

    private void render(ScreenState next) {
        state = next;
        boolean showList = next == ScreenState.RESULTS;
        resultsList.setVisibility(showList ? View.VISIBLE : View.GONE);
        stateScroll.setVisibility(showList ? View.GONE : View.VISIBLE);
        if (showList) {
            int count = works.size();
            resultsCount.setText(getResources().getQuantityString(R.plurals.results_count, count, count));
            return;
        }

        owlDisc.setVisibility(next == ScreenState.WELCOME && !compactHeight ? View.VISIBLE : View.GONE);
        spinner.setVisibility(next == ScreenState.LOADING ? View.VISIBLE : View.GONE);
        retryButton.setVisibility(next == ScreenState.ERROR ? View.VISIBLE : View.GONE);
        boolean books = category == Category.BOOKS;
        switch (next) {
            case WELCOME:
                setStateText(getString(R.string.welcome_title), getString(R.string.welcome_body),
                        getString(books ? R.string.welcome_hint_books : R.string.welcome_hint_papers));
                break;
            case LOADING:
                setStateText(null, getString(books ? R.string.loading_books : R.string.loading_papers), null);
                break;
            case EMPTY:
                setStateText(getString(R.string.empty_title),
                        getString(books ? R.string.empty_body_books : R.string.empty_body_papers, submittedQuery),
                        null);
                break;
            case ERROR:
                setStateText(getString(R.string.error_title),
                        errorMessage.isEmpty() ? getString(R.string.error_fallback) : errorMessage, null);
                break;
            default:
                break;
        }

        stateScroll.scrollTo(0, 0);
        stateColumn.animate().cancel();
        stateColumn.setAlpha(0f);
        stateColumn.animate()
                .alpha(1f)
                .setStartDelay(next == ScreenState.LOADING ? LOADING_REVEAL_DELAY_MS : 0L)
                .setDuration(STATE_FADE_MS)
                .start();
    }

    private void setStateText(String title, String body, String hint) {
        bindOptional(stateTitle, title);
        bindOptional(stateBody, body);
        bindOptional(stateHint, hint);
    }

    private static void bindOptional(TextView view, String text) {
        view.setText(text);
        view.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
    }

    private void updateCategoryViews() {
        boolean books = category == Category.BOOKS;
        styleSegment(booksSegment, books);
        styleSegment(papersSegment, !books);
        queryField.setHint(books ? R.string.search_hint_books : R.string.search_hint_papers);
        showHelper(false);
    }

    private static void styleSegment(TextView segment, boolean selected) {
        segment.setSelected(selected);
        segment.setTextAppearance(selected
                ? R.style.TextAppearance_Minerva_Segment_Selected
                : R.style.TextAppearance_Minerva_Segment);
    }

    private void showHelper(boolean emptyQueryError) {
        helperShowsError = emptyQueryError;
        if (emptyQueryError) {
            helperText.setText(R.string.empty_query);
            helperText.setTextAppearance(R.style.TextAppearance_Minerva_Helper_Error);
        } else {
            helperText.setText(category == Category.BOOKS ? R.string.source_books : R.string.source_papers);
            helperText.setTextAppearance(R.style.TextAppearance_Minerva_Helper);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) {
            imm.hideSoftInputFromWindow(queryField.getWindowToken(), 0);
        }
        root.requestFocus();
    }

    // ---------------------------------------------------------------- restore

    private void restore(Bundle saved) {
        if (saved == null) {
            updateCategoryViews();
            render(ScreenState.WELCOME);
            return;
        }
        category = parseCategory(saved.getString(KEY_CATEGORY));
        String query = saved.getString(KEY_QUERY, "");
        queryField.setText(query);
        queryField.setSelection(query.length());
        submittedQuery = saved.getString(KEY_SUBMITTED, "");
        errorMessage = saved.getString(KEY_ERROR, "");
        updateCategoryViews();

        ScreenState restored = parseState(saved.getString(KEY_STATE));
        if (restored == ScreenState.LOADING) {
            // The previous executor died with the old instance; ask again.
            if (submittedQuery.isEmpty()) {
                render(ScreenState.WELCOME);
            } else {
                startSearch(submittedQuery);
            }
            return;
        }
        if (restored == ScreenState.RESULTS) {
            if (!restoreWorks(saved)) {
                render(submittedQuery.isEmpty() ? ScreenState.WELCOME : ScreenState.EMPTY);
                return;
            }
            adapter.notifyDataSetChanged();
            render(ScreenState.RESULTS);
            resultsList.setSelectionFromTop(saved.getInt(KEY_SCROLL_POSITION, 0),
                    saved.getInt(KEY_SCROLL_OFFSET, 0));
            return;
        }
        render(restored);
    }

    private boolean restoreWorks(Bundle saved) {
        ArrayList<String> ids = saved.getStringArrayList(KEY_IDS);
        ArrayList<String> titles = saved.getStringArrayList(KEY_TITLES);
        ArrayList<String> creators = saved.getStringArrayList(KEY_CREATORS);
        ArrayList<String> details = saved.getStringArrayList(KEY_DETAILS);
        ArrayList<String> urls = saved.getStringArrayList(KEY_URLS);
        ArrayList<String> extensions = saved.getStringArrayList(KEY_EXTENSIONS);
        if (ids == null || titles == null || creators == null || details == null
                || urls == null || extensions == null) {
            return false;
        }
        int size = ids.size();
        if (titles.size() != size || creators.size() != size || details.size() != size
                || urls.size() != size || extensions.size() != size) {
            return false;
        }
        works.clear();
        for (int i = 0; i < size; i++) {
            works.add(new Work(ids.get(i), titles.get(i), creators.get(i), details.get(i),
                    urls.get(i), extensions.get(i)));
        }
        return !works.isEmpty();
    }

    private static Category parseCategory(String name) {
        try {
            return name == null ? Category.BOOKS : Category.valueOf(name);
        } catch (IllegalArgumentException e) {
            return Category.BOOKS;
        }
    }

    private static ScreenState parseState(String name) {
        try {
            return name == null ? ScreenState.WELCOME : ScreenState.valueOf(name);
        } catch (IllegalArgumentException e) {
            return ScreenState.WELCOME;
        }
    }

    // ---------------------------------------------------------------- window insets

    private void enableEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // No-op on API 35+, where edge-to-edge is already enforced for targetSdk 35+.
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            View decor = getWindow().getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        final int gutter = px(R.dimen.minerva_gutter);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = Math.max(bars.bottom, ime.bottom);
            } else {
                // API 29: with adjustResize, the system window inset already includes the keyboard.
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
                DisplayCutout cutout = insets.getDisplayCutout();
                if (cutout != null) {
                    left = Math.max(left, cutout.getSafeInsetLeft());
                    top = Math.max(top, cutout.getSafeInsetTop());
                    right = Math.max(right, cutout.getSafeInsetRight());
                }
            }
            view.setPadding(left, top, right, 0);
            // Lists scroll beneath the navigation bar / keyboard instead of stopping short of it.
            resultsList.setPadding(0, 0, 0, bottom + gutter);
            stateScroll.setPadding(0, 0, 0, bottom);
            return insets;
        });
    }

    // ---------------------------------------------------------------- view construction

    private View buildScreen() {
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(getColor(R.color.minerva_canvas));
        // Focus sink: lets the search field give up focus (and its ring) after submit.
        screen.setFocusable(true);
        screen.setFocusableInTouchMode(true);
        screen.setDefaultFocusHighlightEnabled(false);
        screen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root = screen;

        LinearLayout column = new MaxWidthLinearLayout(this, px(R.dimen.minerva_content_max_width));
        column.setOrientation(LinearLayout.VERTICAL);
        int gutter = px(R.dimen.minerva_gutter);
        column.setPadding(gutter, px(R.dimen.minerva_header_top), gutter, 0);
        screen.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL));

        TextView brand = text(R.style.TextAppearance_Minerva_Brand);
        brand.setText(R.string.app_name);
        brand.setAccessibilityHeading(true);
        column.addView(brand);

        TextView tagline = text(R.style.TextAppearance_Minerva_Subtitle);
        tagline.setText(R.string.tagline);
        // Short windows keep their height for results; the how-it-works row below still explains the app.
        tagline.setVisibility(compactHeight ? View.GONE : View.VISIBLE);
        column.addView(tagline, marginTop(wrap(), px(R.dimen.minerva_tagline_gap)));

        column.addView(buildSegments(), marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(R.dimen.minerva_segment_height)),
                px(R.dimen.minerva_section_gap)));

        column.addView(buildSearchBar(), marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(R.dimen.minerva_search_height)),
                px(R.dimen.minerva_search_gap)));

        helperText = text(R.style.TextAppearance_Minerva_Helper);
        helperText.setPaddingRelative(px(R.dimen.minerva_helper_padding_start), 0, 0, 0);
        helperText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        column.addView(helperText, marginTop(wrap(), px(R.dimen.minerva_small_gap)));

        column.addView(buildHowItWorks(), marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                px(R.dimen.minerva_how_gap)));

        FrameLayout body = new FrameLayout(this);
        body.addView(buildResultsList(), matchParent());
        body.addView(buildStatePanel(), matchParent());
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyParams.topMargin = px(R.dimen.minerva_section_gap);
        column.addView(body, bodyParams);
        return screen;
    }

    /**
     * Persistent short explanation under the source row; stays visible with results.
     * Portrait stacks the label over a full-width, left-aligned sentence; landscape keeps one line.
     */
    private View buildHowItWorks() {
        boolean inline = getResources().getBoolean(R.bool.minerva_how_inline);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(inline ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setPaddingRelative(px(R.dimen.minerva_helper_padding_start), 0, 0, 0);
        // TalkBack reads label and sentence together as one stop.
        row.setScreenReaderFocusable(true);

        TextView label = text(R.style.TextAppearance_Minerva_Label);
        label.setText(R.string.how_label);
        LinearLayout.LayoutParams labelParams = wrap();
        if (inline) {
            labelParams.setMarginEnd(px(R.dimen.minerva_small_gap));
        }
        row.addView(label, labelParams);

        TextView body = text(R.style.TextAppearance_Minerva_HowBody);
        body.setText(R.string.how_body);
        row.addView(body, inline
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : marginTop(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT), px(R.dimen.minerva_how_label_gap)));
        return row;
    }

    private View buildSegments() {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackgroundResource(R.drawable.bg_segment_track);
        int inset = px(R.dimen.minerva_segment_inset);
        track.setPadding(inset, inset, inset, inset);

        booksSegment = segment(R.string.category_books, Category.BOOKS);
        papersSegment = segment(R.string.category_papers, Category.PAPERS);
        track.addView(booksSegment, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        track.addView(papersSegment, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return track;
    }

    private TextView segment(int label, Category value) {
        TextView segment = text(R.style.TextAppearance_Minerva_Segment);
        segment.setText(label);
        segment.setGravity(Gravity.CENTER);
        segment.setBackgroundResource(R.drawable.bg_segment);
        segment.setFocusable(true);
        segment.setOnClickListener(v -> selectCategory(value));
        segment.setAccessibilityDelegate(RADIO_SEMANTICS);
        return segment;
    }

    private View buildSearchBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundResource(R.drawable.bg_search_field);
        bar.setAddStatesFromChildren(true);

        queryField = new EditText(this);
        queryField.setTextAppearance(R.style.TextAppearance_Minerva_Input);
        queryField.setHintTextColor(getColor(R.color.minerva_ink_muted));
        queryField.setBackground(null);
        queryField.setSingleLine(true);
        queryField.setInputType(EditorInfo.TYPE_CLASS_TEXT);
        queryField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        queryField.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        queryField.setSaveEnabled(false); // restored explicitly from the instance bundle
        queryField.setPaddingRelative(px(R.dimen.minerva_input_padding_start), 0, px(R.dimen.minerva_small_gap), 0);
        queryField.setOnEditorActionListener((v, actionId, event) -> {
            boolean enterKey = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enterKey) {
                submitSearch();
                return true;
            }
            return false;
        });
        bar.addView(queryField, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        ImageButton search = new ImageButton(this, null, 0, 0);
        search.setImageResource(R.drawable.ic_search);
        search.setImageTintList(ColorStateList.valueOf(getColor(R.color.minerva_on_accent)));
        search.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        search.setBackgroundResource(R.drawable.btn_search);
        int iconPadding = px(R.dimen.minerva_search_icon_padding);
        search.setPadding(iconPadding, iconPadding, iconPadding, iconPadding);
        search.setContentDescription(getString(R.string.search_action));
        search.setTooltipText(getString(R.string.search_action));
        search.setOnClickListener(v -> submitSearch());
        int size = px(R.dimen.minerva_search_button);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(size, size);
        searchParams.setMarginEnd(px(R.dimen.minerva_search_button_margin));
        bar.addView(search, searchParams);
        return bar;
    }

    private View buildResultsList() {
        resultsList = new ListView(this);
        resultsList.setDivider(null);
        resultsList.setDividerHeight(0);
        resultsList.setSelector(new ColorDrawable(0));
        resultsList.setClipToPadding(false);
        resultsList.setItemsCanFocus(true);
        resultsList.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        resultsList.setVerticalFadingEdgeEnabled(true);
        resultsList.setFadingEdgeLength(px(R.dimen.minerva_list_fade));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        int gap = px(R.dimen.minerva_helper_padding_start);
        header.setPadding(gap, 0, gap, px(R.dimen.minerva_results_header_gap));
        TextView label = text(R.style.TextAppearance_Minerva_Label);
        label.setText(R.string.results_label);
        label.setAccessibilityHeading(true);
        header.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resultsCount = text(R.style.TextAppearance_Minerva_Label);
        resultsCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        header.addView(resultsCount, wrap());
        resultsList.addHeaderView(header, null, false);

        resultsList.setAdapter(adapter);
        return resultsList;
    }

    private View buildStatePanel() {
        stateScroll = new ScrollView(this);
        stateScroll.setFillViewport(true);
        stateScroll.setClipToPadding(false);

        stateColumn = new MaxWidthLinearLayout(this, px(R.dimen.minerva_state_max_width));
        stateColumn.setOrientation(LinearLayout.VERTICAL);
        stateColumn.setGravity(Gravity.CENTER);
        stateColumn.setPadding(0, 0, 0, compactHeight ? 0 : px(R.dimen.minerva_state_optical_lift));
        stateColumn.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        stateScroll.addView(stateColumn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL));

        // Owl medallion: the adaptive-icon foreground carries ~18% transparent margin, so the
        // art is drawn larger than the disc and clipped to it. The dark-ink owl sits on a white
        // disc, the one light spot on the black canvas.
        FrameLayout disc = new FrameLayout(this);
        disc.setBackgroundResource(R.drawable.bg_owl_disc);
        disc.setClipToOutline(true);
        disc.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        ImageView owl = new ImageView(this);
        owl.setImageResource(R.drawable.ic_wisdom_owl_foreground);
        owl.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int art = px(R.dimen.minerva_owl_art);
        disc.addView(owl, new FrameLayout.LayoutParams(art, art, Gravity.CENTER));
        int discSize = px(R.dimen.minerva_owl_disc);
        stateColumn.addView(disc, new LinearLayout.LayoutParams(discSize, discSize));
        owlDisc = disc;

        spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(getColor(R.color.minerva_ink_secondary)));
        spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int spinnerSize = px(R.dimen.minerva_spinner);
        stateColumn.addView(spinner, new LinearLayout.LayoutParams(spinnerSize, spinnerSize));

        int stateGap = px(R.dimen.minerva_state_gap);
        stateTitle = centered(R.style.TextAppearance_Minerva_StateTitle);
        stateTitle.setAccessibilityHeading(true);
        stateColumn.addView(stateTitle, marginTop(wrap(), stateGap));
        stateBody = centered(R.style.TextAppearance_Minerva_StateBody);
        stateColumn.addView(stateBody, marginTop(wrap(), px(R.dimen.minerva_small_gap)));
        stateHint = centered(R.style.TextAppearance_Minerva_StateHint);
        stateColumn.addView(stateHint, marginTop(wrap(), stateGap));

        retryButton = tonalButton();
        retryButton.setText(R.string.retry);
        int retryPadding = px(R.dimen.minerva_retry_padding);
        retryButton.setPaddingRelative(retryPadding, 0, retryPadding, 0);
        retryButton.setOnClickListener(v -> {
            if (!submittedQuery.isEmpty()) {
                startSearch(submittedQuery);
            }
        });
        stateColumn.addView(retryButton, marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(R.dimen.minerva_download_height)),
                px(R.dimen.minerva_small_gap)));
        return stateScroll;
    }

    private View buildCard() {
        FrameLayout slot = new FrameLayout(this);
        slot.setPadding(0, 0, 0, px(R.dimen.minerva_card_gap));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        int padding = px(R.dimen.minerva_card_padding);
        card.setPadding(padding, padding, padding, px(R.dimen.minerva_card_padding_bottom));
        slot.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        RowHolder holder = new RowHolder();
        holder.title = text(R.style.TextAppearance_Minerva_CardTitle);
        holder.title.setMaxLines(3);
        holder.title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(holder.title, wrap());

        holder.creator = text(R.style.TextAppearance_Minerva_CardBody);
        holder.creator.setMaxLines(2);
        holder.creator.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(holder.creator, marginTop(wrap(), px(R.dimen.minerva_card_line_gap)));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        holder.meta = text(R.style.TextAppearance_Minerva_CardMeta);
        holder.meta.setSingleLine(true);
        holder.meta.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(holder.meta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        holder.download = tonalButton();
        holder.download.setText(R.string.download);
        holder.download.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_download, 0, 0, 0);
        holder.download.setCompoundDrawablePadding(px(R.dimen.minerva_download_icon_gap));
        holder.download.setCompoundDrawableTintList(ColorStateList.valueOf(getColor(R.color.minerva_ink)));
        holder.download.setOnClickListener(downloadClick);
        LinearLayout.LayoutParams downloadParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, px(R.dimen.minerva_download_height));
        downloadParams.setMarginStart(px(R.dimen.minerva_small_gap));
        footer.addView(holder.download, downloadParams);
        card.addView(footer, marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                px(R.dimen.minerva_card_line_gap)));

        slot.setTag(holder);
        return slot;
    }

    private Button tonalButton() {
        Button button = new Button(this, null, 0, 0);
        button.setTextAppearance(R.style.TextAppearance_Minerva_Button);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundResource(R.drawable.btn_tonal);
        int horizontal = px(R.dimen.minerva_download_padding);
        button.setPaddingRelative(horizontal, 0, horizontal, 0);
        button.setMinWidth(px(R.dimen.minerva_download_height));
        button.setFocusable(true);
        return button;
    }

    private final View.OnClickListener downloadClick = v -> {
        Object tag = v.getTag();
        if (tag instanceof Integer) {
            int position = (Integer) tag;
            if (position >= 0 && position < works.size()) {
                download(works.get(position));
            }
        }
    };

    // ---------------------------------------------------------------- small helpers

    private int px(int dimen) {
        return getResources().getDimensionPixelSize(dimen);
    }

    private TextView text(int appearance) {
        TextView view = new TextView(this);
        view.setTextAppearance(appearance);
        return view;
    }

    private TextView centered(int appearance) {
        TextView view = text(appearance);
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        return view;
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static LinearLayout.LayoutParams marginTop(LinearLayout.LayoutParams params, int margin) {
        params.topMargin = margin;
        return params;
    }

    private static String plain(String value) {
        return value == null ? "" : value.trim();
    }

    private static final View.AccessibilityDelegate RADIO_SEMANTICS = new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(host.isSelected());
        }
    };

    private final class QueryWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            if (helperShowsError) {
                showHelper(false);
            }
            // Clearing the field is a reset: drop any in-flight search and old results.
            if (s.toString().trim().isEmpty() && state != ScreenState.WELCOME) {
                resetToWelcome();
            }
        }
    }

    private static final class RowHolder {
        TextView title;
        TextView creator;
        TextView meta;
        Button download;
    }

    private final class WorkAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return works.size();
        }

        @Override
        public Work getItem(int position) {
            return works.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return false; // the card itself is not an action; its Download button is
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView != null ? convertView : buildCard();
            RowHolder holder = (RowHolder) row.getTag();
            Work work = works.get(position);

            String title = plain(work.getTitle());
            if (title.isEmpty()) {
                title = getString(R.string.untitled);
            }
            holder.title.setText(title);
            bindOptional(holder.creator, plain(work.getCreator()));

            String detail = plain(work.getDetail());
            String extension = plain(work.getExtension()).toUpperCase(Locale.ROOT);
            String meta = detail.isEmpty() || extension.isEmpty()
                    ? detail + extension
                    : detail + getString(R.string.meta_separator) + extension;
            bindOptional(holder.meta, meta);

            holder.download.setTag(position);
            holder.download.setContentDescription(getString(R.string.download_description, title));
            return row;
        }
    }

    /** Caps width (tablets, landscape) and lets the parent centre it. */
    private static final class MaxWidthLinearLayout extends LinearLayout {
        private final int maxWidth;

        MaxWidthLinearLayout(Context context, int maxWidth) {
            super(context);
            this.maxWidth = maxWidth;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (MeasureSpec.getSize(widthMeasureSpec) > maxWidth) {
                widthMeasureSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY);
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }
}
