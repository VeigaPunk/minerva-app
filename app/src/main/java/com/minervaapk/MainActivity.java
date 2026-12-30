package com.minervaapk;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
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
import com.minervaapk.download.DownloadState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Single screen: pick Books or Papers, search, download, open. Views are built in code. */
public final class MainActivity extends Activity {

    private static final String KEY_QUERY = "minerva.query";
    private static final String KEY_CATEGORY = "minerva.category";
    private static final String KEY_STATE = "minerva.state";
    private static final String KEY_SUBMITTED = "minerva.submitted";
    private static final String KEY_ERROR = "minerva.error";
    private static final String KEY_WORKS = "minerva.works";
    private static final String KEY_DOWNLOADS = "minerva.downloads";
    private static final String KEY_SCROLL_POSITION = "minerva.scroll.position";
    private static final String KEY_SCROLL_OFFSET = "minerva.scroll.offset";

    /** Strings each work takes up in {@link #KEY_WORKS}. */
    private static final int WORK_FIELDS = 6;

    /** Loading text waits this long before fading in, so fast answers never flash a spinner. */
    private static final long LOADING_REVEAL_DELAY_MS = 180L;
    private static final long STATE_FADE_MS = 160L;
    /** Below this window height (phone landscape, split screen) the state panel drops the owl. */
    private static final int COMPACT_HEIGHT_DP = 480;

    private static final String TAG = "Minerva";

    private enum ScreenState { WELCOME, LOADING, RESULTS, EMPTY, NO_OPEN_PDF, ERROR }

    private final ArrayList<Work> works = new ArrayList<>();

    private CatalogRepository repository;
    private DownloadDispatcher downloads;
    private WorkAdapter adapter;
    private Ui ui;
    private BackToStart back;
    private Toast toast;

    private Category category = Category.BOOKS;
    private ScreenState state = ScreenState.WELCOME;
    private String submittedQuery = "";
    private String errorMessage = "";
    /** Bumped on every new search or cancel; callbacks carrying an older value are dropped. */
    private int searchGeneration;
    private boolean compactHeight;
    private boolean headerCompact;
    private boolean headerTiny;

    private View root;
    private LinearLayout column;
    private ScrollView headerScroll;
    private View segmentsBar;
    private TextView tagline;
    private TextView brand;
    private View howItWorks;
    private EditText queryField;
    private ImageButton clearButton;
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
    private Button stateAction;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repository = new CatalogRepository();
        downloads = (DownloadDispatcher) getLastNonConfigurationInstance();
        if (downloads == null) {
            downloads = new DownloadDispatcher(getApplicationContext());
            if (savedInstanceState != null) {
                downloads.restore(savedInstanceState.getBundle(KEY_DOWNLOADS));
            }
        }
        downloads.setListener(this::onDownloadEvent);
        ui = new Ui(this);
        back = new BackToStart(this, this::resetToWelcome);
        adapter = new WorkAdapter(ui, works, downloads::stateOf, this::downloadOrOpen);
        compactHeight = getResources().getConfiguration().screenHeightDp < COMPACT_HEIGHT_DP;

        setContentView(buildScreen());
        int gutter = ui.px(R.dimen.minerva_gutter);
        int topPad = ui.px(R.dimen.minerva_header_top);
        EdgeToEdge.install(getWindow(), root, bottom -> {
            // Lift the whole column (header included) above the keyboard or navigation bar, not only the list.
            column.setPadding(gutter, topPad, gutter, bottom);
            resultsList.setPadding(0, 0, 0, gutter);
            stateScroll.setPadding(0, 0, 0, 0);
            updateHeaderForSpace();
            root.post(this::updateHeaderForSpace);
        });
        restore(savedInstanceState);
        queryField.addTextChangedListener(new QueryWatcher());
        // Keep the field unfocused on launch so the screen opens calm, without a cursor ring.
        root.requestFocus();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_QUERY, limit(queryField.getText().toString(), 1024));
        outState.putString(KEY_CATEGORY, category.name());
        outState.putString(KEY_STATE, state.name());
        outState.putString(KEY_SUBMITTED, limit(submittedQuery, 1024));
        outState.putString(KEY_ERROR, limit(errorMessage, 1024));
        outState.putBundle(KEY_DOWNLOADS, downloads.save());
        if (state != ScreenState.RESULTS) {
            return;
        }
        ArrayList<String> fields = new ArrayList<>(works.size() * WORK_FIELDS);
        for (Work work : works) {
            Collections.addAll(fields, work.getId(), work.getTitle(), work.getCreator(),
                    work.getDetail(), work.getDownloadUrl(), work.getExtension());
        }
        outState.putStringArrayList(KEY_WORKS, fields);
        outState.putInt(KEY_SCROLL_POSITION, resultsList.getFirstVisiblePosition());
        View first = resultsList.getChildAt(0);
        outState.putInt(KEY_SCROLL_OFFSET, first == null ? 0 : first.getTop() - resultsList.getPaddingTop());
    }

    /** Keeps following downloads through a rotation, including one that is still being prepared. */
    @Override
    public Object onRetainNonConfigurationInstance() {
        return downloads;
    }

    /** Also runs when the notification shade closes, where a download may have been cancelled. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            downloads.refresh();
        }
    }

    /** Android 12 and older; newer versions use the callback in {@link BackToStart}. */
    @Override
    @SuppressLint("GestureBackNavigation") // the gesture is covered there, without needing AndroidX
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!back.handleBackPressed()) {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        searchGeneration++;
        repository.cancelPendingSearch();
        repository.getSearchExecutor().shutdownNow();
        if (isChangingConfigurations()) {
            downloads.setListener(null);
        } else {
            downloads.close();
        }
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
        render(CatalogRepository.NO_OPEN_PDF.equals(errorMessage) ? ScreenState.NO_OPEN_PDF : ScreenState.ERROR);
    }

    /** Shows plain-language strings for known failures and keeps raw transport details in the log only. */
    private String userFacingError(String raw) {
        if (raw == null || raw.isEmpty()) {
            return getString(R.string.error_fallback);
        }
        Log.d(TAG, "Search failed: " + raw);
        if (CatalogRepository.PDF_UNAVAILABLE.equals(raw)) return getString(R.string.download_unavailable);
        if ("Enter a search term.".equals(raw)) return getString(R.string.empty_query);
        if ("Use a search term of 512 characters or fewer.".equals(raw)) return getString(R.string.error_query_long);
        if ("Choose Books or Papers.".equals(raw)) return getString(R.string.error_choose_category);
        if (raw.contains("too many requests")) return getString(R.string.error_busy);
        if (raw.contains("took too long")) return getString(R.string.error_timeout);
        if (raw.contains("Could not reach")) return getString(R.string.error_unreachable);
        if (raw.contains("HTTP ")) return getString(R.string.error_service);
        if (raw.contains("redirect") || raw.contains("unreadable")) return getString(R.string.error_bad_response);
        if (raw.contains("too large")) return getString(R.string.error_too_large);
        Log.w(TAG, "Unmapped search failure: " + raw);
        return getString(R.string.error_fallback);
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

    private void downloadOrOpen(Work work) {
        if (downloads.stateOf(work) == DownloadState.DONE) {
            open(work);
        } else {
            downloads.enqueue(work);
        }
    }

    private void open(Work work) {
        Intent view = downloads.openIntent(work);
        if (view == null) {
            showToast(getString(R.string.open_missing), Toast.LENGTH_LONG);
            return;
        }
        try {
            startActivity(view);
        } catch (ActivityNotFoundException | SecurityException noReader) {
            showToast(getString(R.string.open_no_app, work.getExtension().toUpperCase(Locale.ROOT)), Toast.LENGTH_LONG);
        }
    }

    private void openDownloads() {
        try {
            startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch (ActivityNotFoundException | SecurityException noDownloadsApp) {
            showToast(getString(R.string.downloads_unavailable), Toast.LENGTH_LONG);
        }
    }

    private void onDownloadEvent(DownloadDispatcher.Event event) {
        adapter.notifyDataSetChanged();
        switch (event) {
            case STARTED:
                showToast(getString(R.string.download_started), Toast.LENGTH_SHORT);
                break;
            case NOT_STARTED:
                showToast(getString(R.string.download_unsupported), Toast.LENGTH_LONG);
                break;
            case UNAVAILABLE:
                showToast(getString(R.string.download_unavailable), Toast.LENGTH_LONG);
                break;
            case FAILED:
                // In the background Download Manager's own notification says so; the button does here.
                if (hasWindowFocus()) {
                    showToast(getString(R.string.download_failed), Toast.LENGTH_LONG);
                }
                break;
            default:
                break;
        }
    }

    private void showToast(String message, int duration) {
        if (toast != null) {
            toast.cancel();
        }
        toast = Toast.makeText(this, message, duration);
        toast.show();
    }

    // ---------------------------------------------------------------- state rendering

    private void render(ScreenState next) {
        state = next;
        back.setEnabled(next != ScreenState.WELCOME);
        applyHeaderChrome();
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
        boolean retry = next == ScreenState.ERROR;
        stateAction.setVisibility(retry || next == ScreenState.WELCOME ? View.VISIBLE : View.GONE);
        stateAction.setText(retry ? R.string.retry : R.string.open_downloads);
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
            case NO_OPEN_PDF:
                setStateText(getString(R.string.empty_title), CatalogRepository.NO_OPEN_PDF, null);
                break;
            case ERROR:
                setStateText(getString(R.string.error_title), userFacingError(errorMessage), null);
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
        Ui.bindOptional(stateTitle, title);
        Ui.bindOptional(stateBody, body);
        Ui.bindOptional(stateHint, hint);
    }

    private void applyHeaderChrome() {
        // A short window has room for the name and the explanation, or for results, not both.
        boolean showIntro = (!compactHeight || state == ScreenState.WELCOME) && !headerCompact;
        brand.setVisibility(showIntro ? View.VISIBLE : View.GONE);
        howItWorks.setVisibility(showIntro ? View.VISIBLE : View.GONE);
        tagline.setVisibility(!compactHeight && !headerCompact ? View.VISIBLE : View.GONE);
        helperText.setVisibility(headerCompact && !helperShowsError ? View.GONE : View.VISIBLE);
        segmentsBar.setVisibility(headerTiny ? View.GONE : View.VISIBLE);
    }

    /**
     * Keeps the search bar reachable above the keyboard and in short windows. Tight space drops the
     * secondary header lines; tiny space also drops the segments and gives the header a bounded
     * height, since a WRAP_CONTENT ScrollView in a weighted column never gets room to scroll.
     */
    private void updateHeaderForSpace() {
        if (column == null || headerScroll == null || column.getHeight() == 0) {
            return;
        }
        int unit = ui.px(R.dimen.minerva_search_height);
        int available = column.getHeight() - column.getPaddingTop() - column.getPaddingBottom()
                - ui.px(R.dimen.minerva_section_gap);
        boolean compact = available < 5 * unit;
        boolean tiny = available < 3 * unit;
        if (compact != headerCompact || tiny != headerTiny) {
            headerCompact = compact;
            headerTiny = tiny;
            applyHeaderChrome();
        }
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) headerScroll.getLayoutParams();
        int targetHeight = tiny ? Math.max(unit, available) : ViewGroup.LayoutParams.WRAP_CONTENT;
        if (params.height != targetHeight) {
            params.height = targetHeight;
            headerScroll.setLayoutParams(params);
        }
        if (headerCompact) {
            headerScroll.post(() -> {
                if (headerScroll.getHeight() == 0) return;
                int[] field = new int[2];
                int[] scroll = new int[2];
                queryField.getLocationInWindow(field);
                headerScroll.getLocationInWindow(scroll);
                int fieldTop = field[1] - scroll[1] + headerScroll.getScrollY();
                int target = fieldTop - Math.max(0, (headerScroll.getHeight() - queryField.getHeight()) / 2);
                headerScroll.scrollTo(0, Math.max(0, target));
            });
        }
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
        helperText.setVisibility(headerCompact && !emptyQueryError ? View.GONE : View.VISIBLE);
        if (emptyQueryError) {
            helperText.setText(R.string.empty_query);
            helperText.setTextAppearance(R.style.TextAppearance_Minerva_Helper_Error);
        } else {
            helperText.setText(category == Category.BOOKS ? R.string.source_books : R.string.source_papers);
            helperText.setTextAppearance(R.style.TextAppearance_Minerva_Helper);
        }
    }

    private void clearQuery() {
        queryField.setText("");
        queryField.requestFocus();
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) {
            imm.showSoftInput(queryField, 0);
        }
    }

    private void updateClearButton() {
        clearButton.setVisibility(queryField.length() == 0 ? View.GONE : View.VISIBLE);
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
        queryField.setSelection(queryField.getText().length());
        updateClearButton();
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
        if (restored == ScreenState.ERROR && CatalogRepository.NO_OPEN_PDF.equals(errorMessage)) {
            restored = ScreenState.NO_OPEN_PDF;
        }
        render(restored);
    }

    private boolean restoreWorks(Bundle saved) {
        ArrayList<String> fields = saved.getStringArrayList(KEY_WORKS);
        if (fields == null || fields.size() % WORK_FIELDS != 0) {
            return false;
        }
        works.clear();
        for (int i = 0; i < fields.size(); i += WORK_FIELDS) {
            works.add(new Work(fields.get(i), fields.get(i + 1), fields.get(i + 2),
                    fields.get(i + 3), fields.get(i + 4), fields.get(i + 5)));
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

    private static String limit(String value, int max) {
        return value == null ? "" : value.substring(0, Math.min(value.length(), max));
    }

    private static ScreenState parseState(String name) {
        try {
            return name == null ? ScreenState.WELCOME : ScreenState.valueOf(name);
        } catch (IllegalArgumentException e) {
            return ScreenState.WELCOME;
        }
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

        column = new MaxWidthLinearLayout(this, ui.px(R.dimen.minerva_content_max_width));
        column.setOrientation(LinearLayout.VERTICAL);
        int gutter = ui.px(R.dimen.minerva_gutter);
        column.setPadding(gutter, ui.px(R.dimen.minerva_header_top), gutter, 0);
        column.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop) updateHeaderForSpace();
        });
        screen.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL));

        headerScroll = new ScrollView(this);
        headerScroll.setVerticalScrollBarEnabled(false);
        LinearLayout headerContent = new LinearLayout(this);
        headerContent.setOrientation(LinearLayout.VERTICAL);
        headerScroll.addView(headerContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(headerScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        brand = ui.text(R.style.TextAppearance_Minerva_Brand);
        brand.setText(R.string.app_name);
        brand.setAccessibilityHeading(true);
        headerContent.addView(brand);

        tagline = ui.text(R.style.TextAppearance_Minerva_Subtitle);
        tagline.setText(R.string.tagline);
        // Short windows keep their height for results; the how-it-works row below still explains the app.
        tagline.setVisibility(compactHeight ? View.GONE : View.VISIBLE);
        headerContent.addView(tagline, Ui.marginTop(Ui.wrap(), ui.px(R.dimen.minerva_tagline_gap)));

        segmentsBar = buildSegments();
        headerContent.addView(segmentsBar, Ui.marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(R.dimen.minerva_segment_height)),
                ui.px(R.dimen.minerva_section_gap)));

        headerContent.addView(buildSearchBar(), Ui.marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(R.dimen.minerva_search_height)),
                ui.px(R.dimen.minerva_search_gap)));

        helperText = ui.text(R.style.TextAppearance_Minerva_Helper);
        helperText.setPaddingRelative(ui.px(R.dimen.minerva_helper_padding_start), 0, 0, 0);
        helperText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        headerContent.addView(helperText, Ui.marginTop(Ui.wrap(), ui.px(R.dimen.minerva_small_gap)));

        howItWorks = buildHowItWorks();
        headerContent.addView(howItWorks, Ui.marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                ui.px(R.dimen.minerva_how_gap)));

        FrameLayout body = new FrameLayout(this);
        body.addView(buildResultsList(), Ui.matchParent());
        body.addView(buildStatePanel(), Ui.matchParent());
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyParams.topMargin = ui.px(R.dimen.minerva_section_gap);
        column.addView(body, bodyParams);
        return screen;
    }

    /**
     * Persistent short explanation under the source row; stays visible with results, except in short windows.
     * Portrait stacks the label over a full-width, left-aligned sentence; landscape keeps one line.
     */
    private View buildHowItWorks() {
        boolean inline = getResources().getBoolean(R.bool.minerva_how_inline);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(inline ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setPaddingRelative(ui.px(R.dimen.minerva_helper_padding_start), 0, 0, 0);
        // TalkBack reads label and sentence together as one stop.
        row.setScreenReaderFocusable(true);

        TextView label = ui.text(R.style.TextAppearance_Minerva_Label);
        label.setText(R.string.how_label);
        LinearLayout.LayoutParams labelParams = Ui.wrap();
        if (inline) {
            labelParams.setMarginEnd(ui.px(R.dimen.minerva_small_gap));
        }
        row.addView(label, labelParams);

        TextView body = ui.text(R.style.TextAppearance_Minerva_HowBody);
        body.setText(R.string.how_body);
        row.addView(body, inline
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : Ui.marginTop(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT), ui.px(R.dimen.minerva_how_label_gap)));
        return row;
    }

    private View buildSegments() {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackgroundResource(R.drawable.bg_segment_track);

        booksSegment = segment(R.string.category_books, Category.BOOKS);
        papersSegment = segment(R.string.category_papers, Category.PAPERS);
        track.addView(booksSegment, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        track.addView(papersSegment, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return track;
    }

    private TextView segment(int label, Category value) {
        TextView segment = ui.text(R.style.TextAppearance_Minerva_Segment);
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
        queryField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1024)});
        queryField.setSaveEnabled(false); // restored explicitly from the instance bundle
        queryField.setPaddingRelative(ui.px(R.dimen.minerva_input_padding_start), 0, ui.px(R.dimen.minerva_small_gap), 0);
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

        int size = ui.px(R.dimen.minerva_search_button);
        clearButton = iconButton(R.drawable.ic_clear, R.color.minerva_ink_secondary, R.drawable.btn_clear, R.string.clear_action);
        clearButton.setVisibility(View.GONE);
        clearButton.setOnClickListener(v -> clearQuery());
        bar.addView(clearButton, new LinearLayout.LayoutParams(size, size));

        ImageButton search = iconButton(R.drawable.ic_search, R.color.minerva_on_accent, R.drawable.btn_search, R.string.search_action);
        search.setOnClickListener(v -> submitSearch());
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(size, size);
        searchParams.setMarginEnd(ui.px(R.dimen.minerva_search_button_margin));
        bar.addView(search, searchParams);
        return bar;
    }

    private ImageButton iconButton(int icon, int tint, int background, int label) {
        ImageButton button = new ImageButton(this, null, 0, 0);
        button.setImageResource(icon);
        button.setImageTintList(ColorStateList.valueOf(getColor(tint)));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setBackgroundResource(background);
        int padding = ui.px(R.dimen.minerva_search_icon_padding);
        button.setPadding(padding, padding, padding, padding);
        button.setContentDescription(getString(label));
        button.setTooltipText(getString(label));
        return button;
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
        resultsList.setFadingEdgeLength(ui.px(R.dimen.minerva_list_fade));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        int gap = ui.px(R.dimen.minerva_helper_padding_start);
        header.setPadding(gap, 0, gap, ui.px(R.dimen.minerva_results_header_gap));
        TextView label = ui.text(R.style.TextAppearance_Minerva_Label);
        label.setText(R.string.results_label);
        label.setAccessibilityHeading(true);
        header.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resultsCount = ui.text(R.style.TextAppearance_Minerva_Label);
        resultsCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        header.addView(resultsCount, Ui.wrap());
        resultsList.addHeaderView(header, null, false);

        resultsList.setAdapter(adapter);
        return resultsList;
    }

    private View buildStatePanel() {
        stateScroll = new ScrollView(this);
        stateScroll.setFillViewport(true);
        stateScroll.setClipToPadding(false);

        stateColumn = new MaxWidthLinearLayout(this, ui.px(R.dimen.minerva_state_max_width));
        stateColumn.setOrientation(LinearLayout.VERTICAL);
        stateColumn.setGravity(Gravity.CENTER);
        stateColumn.setPadding(0, 0, 0, compactHeight ? 0 : ui.px(R.dimen.minerva_state_optical_lift));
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
        int art = ui.px(R.dimen.minerva_owl_art);
        disc.addView(owl, new FrameLayout.LayoutParams(art, art, Gravity.CENTER));
        int discSize = ui.px(R.dimen.minerva_owl_disc);
        stateColumn.addView(disc, new LinearLayout.LayoutParams(discSize, discSize));
        owlDisc = disc;

        spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(getColor(R.color.minerva_ink_secondary)));
        spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int spinnerSize = ui.px(R.dimen.minerva_spinner);
        stateColumn.addView(spinner, new LinearLayout.LayoutParams(spinnerSize, spinnerSize));

        int stateGap = ui.px(R.dimen.minerva_state_gap);
        stateTitle = ui.centered(R.style.TextAppearance_Minerva_StateTitle);
        stateTitle.setAccessibilityHeading(true);
        stateColumn.addView(stateTitle, Ui.marginTop(Ui.wrap(), stateGap));
        stateBody = ui.centered(R.style.TextAppearance_Minerva_StateBody);
        stateColumn.addView(stateBody, Ui.marginTop(Ui.wrap(), ui.px(R.dimen.minerva_small_gap)));
        stateHint = ui.centered(R.style.TextAppearance_Minerva_StateHint);
        stateColumn.addView(stateHint, Ui.marginTop(Ui.wrap(), stateGap));

        stateAction = ui.tonalButton();
        int actionPadding = ui.px(R.dimen.minerva_retry_padding);
        stateAction.setPaddingRelative(actionPadding, 0, actionPadding, 0);
        stateAction.setOnClickListener(v -> {
            if (state == ScreenState.WELCOME) {
                openDownloads();
            } else if (!submittedQuery.isEmpty()) {
                startSearch(submittedQuery);
            }
        });
        stateColumn.addView(stateAction, Ui.marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(R.dimen.minerva_download_height)),
                ui.px(R.dimen.minerva_small_gap)));
        return stateScroll;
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
            updateClearButton();
            if (helperShowsError) {
                showHelper(false);
            }
            // Clearing the field is a reset: drop any in-flight search and old results.
            if (s.toString().trim().isEmpty() && state != ScreenState.WELCOME) {
                resetToWelcome();
            }
        }
    }
}
