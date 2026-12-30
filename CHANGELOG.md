# Changelog

## 1.3.1 — 2026-12-30

- Finished and running downloads are remembered after the app is closed, so a result offers **Open** again instead of a second copy.
- Up to three downloads are prepared at the same time. Preparing shows a spinner, takes at most 45 seconds and stops when you tap **Cancel**.
- Tapping a result shows its full title, authors and details.
- The format comes first in a result's details, so it is no longer cut off on narrow screens or at large text sizes.
- Searching an arXiv ID goes straight to arXiv.
- The search bar stays above the keyboard and can be reached by scrolling in landscape, split screen and short windows.
- Errors use plain words, and connection problems are told apart from a paper that has no free PDF.

## 1.3.0 — 2026-12-21

- Much smaller APK: the bundled fonts leave out icon glyphs the app never used, and release builds are shrunk.
- Rotating or leaving the screen right after tapping Download no longer drops the download.
- A result's button now follows its download: Preparing, Downloading, then **Open** to read it in your EPUB or PDF app. A failed download offers another try, and a second tap no longer downloads the same file twice.
- **Open Downloads** on the start screen goes to your saved files.
- Back returns from results, or stops a search, to the start screen before it leaves the app.
- A clear button in the search field, and more room for results on short screens such as a phone in landscape.
- Books and Papers have full-size touch targets, TalkBack reads each result as one item, and results keep their year and format readable at large font sizes.

## 1.2.1 — 2026-12-08

- PDF downloads are checked before they start: a link that leads to a web page instead of a PDF, such as some Semantic Scholar open-access links, is no longer saved as a `.pdf` file. A DOI whose only open-access link is not a PDF now reports that no open-access PDF was found.
- Google Play build: Project Gutenberg results leave out audiobooks and other items with no EPUB or PDF; a book offered only as a PDF downloads that PDF.

## 1.2 — 2026-11-29

- LibGen and Sci-Hub are now the default-first providers for books and DOI papers.
- Project Gutenberg, Crossref, arXiv, and Semantic Scholar remain as fallbacks.
- OLED-black reading interface with JetBrains Mono NL typography and responsive portrait/landscape layouts.
- First public source release under GPL-3.0-or-later, with F-Droid build and store metadata.
- Launcher artwork generated with ChatGPT and released under CC0 1.0.

## 1.1 — 2026-11-28

- OLED-black interface, embedded JetBrains Mono NL Nerd Font, and Wisdom Owl launcher icons.
- Polished compact and landscape layouts.

## 1.0 — 2026-11-28

- Initial native Android prototype: book and paper search, direct downloads through Android's Download Manager.
