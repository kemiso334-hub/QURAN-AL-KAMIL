# Audit Report — QURAN AL-KAMIL v7 (B1 + B2 Integration)

## 1. B2 (Current app) structure

Project: QURAN-AL-KAMIL, v6.1, commit 8391903.
- Single Activity app (MainActivity.kt).
- Databases: quran.db (1.5 MB, tables: surahs, ayahs), tafsir.db (258 KB).
- Features: surah list, reading, search (diacritic-insensitive), bookmarks, settings, tafsir (Jalalayn/Ibn Kathir/As-Saadi), night mode, font size, last position, daily verse notification, PDF tafsir import, back stack, surah nav.

## 2. quran.db schema (B2)

- surahs(id, name, ayah_count)
- ayahs(surah_id, ayah_number, text)

Simple, no word-level or tafsir data.

## 3. tafsir.db (B2)

Small (258KB). Contains tafsir for Al-Fatiha only (Jalalayn, Ibn Kathir, As-Saadi). Limited coverage.

## 4. B1 (tafsir-mcp) structure

Python MCP server. Data: single SQLite DB ~214 MB, downloaded from Hugging Face at first run. License: code MIT, data CC BY 4.0 (attribution required; commercial redistribution needs permission). Data source: Tafsir Center for Quranic Studies.

Schema (from SCHEMA_NOTES.md): surah_content, surah_stats, ayah_content_irab, ayah_content_tajweed, ayah_content_nozool, tafsir_tabary, tafsir_katheer, tafsir_baghawy, tafsir_saadi, tafsir_moyassar, QuranTafseer, word_content_rasm, word_content_meaning, word_content_irab, word_content_sarf, word_statistics, qeraat_info, mokhtasar_fawaed.

Coverage: 6,236 ayahs, 77,432 words, 1,891 roots, 201 asbab al-nuzul, 2,212 fawaed (604 pages).

## 5. Data comparison

| Feature | B2 | B1 |
|---|---|---|
| Quran text | basic | full (Uthmani) |
| Tafsir | partial (Al-Fatiha) | 8 sources, full coverage |
| Word analysis | no | irab/sarf/meaning/root |
| Roots | no | 1,891 |
| Asbab al-nuzul | no | 201 |
| Qiraat | no | yes |
| Surah info | basic | detailed |
| Page fawaed | no | 2,212 |

## 6. Gap analysis

- B2 lacks word-level, root, qiraat, asbab, detailed surah info, full tafsir coverage.
- B1 DB is 214 MB — too large for APK. Must be downloaded (Offline First download manager).
- License: CC BY 4.0 requires attribution; commercial redistribution needs permission from Tafsir Center.

## 7. Files to add/change

Add: Download manager (WorkManager) for DB fetch + resume + verify; SQLite access layer for B1 schema (TafsirStore, WordStore, RootStore); UI for tafsir picker, comparison, word analysis, root browser, asbab view, qiraat view, surah info; offline verification.

Change: MainActivity.kt (large refactor or split); Manifest permissions; build.gradle (WorkManager).

Keep: All v6.1 features.

## 8. Risks

- 214 MB DB download on mobile (data cost, storage). Need size display + selective download.
- SQLite on Android handles 214MB fine (read-only).
- No MCP dependency: app reads DB directly.
- License compliance: attribute Tafsir Center.

## 9. Recommended phases

Phase 1 (audit): done.
Phase 2: Obtain B1 DB, verify schema, build minimal reader.
Phase 3: Integrate tafsir picker + comparison + search.
Phase 4: Word analysis + roots + asbab + qiraat + surah info.
Phase 5: Download manager (offline first).
Phase 6: Tests + build.

## 11. Verified B1 DB (downloaded & verified)

- Source: Hugging Face dataset `tafsircenter/tafsir-mcp-data`, file `quran.db`.
- Size on disk: ~224 MB (logical 214 MB). SHA256: `10e61f615ab5e6a3440e8ecc8ba1dc2273d12cd9048752760fe53a44d191cc27` ✅ matches.
- Tables: 20 data tables + FTS5 (ayah_fts).
- All tafsir tables have 6,236 rows (full coverage).
- word_* tables: 77,432 rows.
- surah_content/stats: 114 rows.
- asbab al-nuzul: 201 rows.

## 12. Implementation plan for v7

1. Add download manager (WorkManager) to fetch B1 DB with resume + SHA256 verify + progress UI.
2. Add TafsirStore/WordStore/RootStore SQLite accessors.
3. Tafsir picker + comparison view in ayah page.
4. Word analysis view (irab/sarf/meaning/root) + all occurrences of root.
5. Asbab al-nuzul + Qiraat views.
6. Surah info + stats + page fawaed.
7. Smart search across tafsir + roots.
8. Keep all v6.1 features.
9. Build via GitHub Actions.

## 13. License

Data: CC BY 4.0 — attribution to Tafsir Center required. Commercial redistribution needs permission. App will display attribution.
