# Changelog

## Unreleased

- Much smaller APK: the bundled fonts leave out icon glyphs the app never used, and release builds are shrunk.
- Rotating or leaving the screen right after tapping Download no longer drops the download.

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
