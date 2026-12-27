# Architecture & Design Decisions

Approved during pre-build review (2026-12-25):

1. **Repository Layout**: Spring Boot service in `Backend/` serves static HTML, CSS and vanilla JavaScript authored in `Frontend/`; Maven packages the frontend into the app's `/static` classpath (same origin, no CORS needed).
2. **Java & Build**: Targets Java 17 (`<maven.compiler.release>17</maven.compiler.release>` and Java 17 Docker images). Local builds use installed JDK 25 + Maven Wrapper (`Backend/mvnw.cmd`).
3. **Database & Synthetic Seed Data**:
   - MySQL 8 schema in `database/schema.sql` includes `users`, `companies`, `market_data`, `news_alerts`, `audit_reports`, and `company_fundamentals`. Account passwords are BCrypt hashes; audit reports are associated with their authenticated owner.
   - Clearly-labelled synthetic seed CSVs live in `Backend/src/main/resources/data/synthetic/` and are only loaded when `SCOPEWING_IMPORT_SYNTHETIC_DATA=true`. Every synthetic record is flagged `is_synthetic=true` and `source='SYNTHETIC_TEST_DATA'`.
   - Yahoo Finance search resolves only NSE/BSE equity tickers (`.NS` / `.BO`); chart history and quote-summary fundamentals are fetched with allowlisted HTTPS and Yahoo cookie/crumb handling. Quotes and fundamentals use a 2–5 minute in-memory cache, with MySQL price caching where available. Synthetic records are never sent to Yahoo, and market responses explicitly distinguish `LIVE_YAHOO` from `PREVIEW_FALLBACK`; unavailable live ratios remain `N/A`.
4. **Approved Dependencies**:
   - Spring Boot 3.5.0 starters: `web`, `validation`, `jdbc`, `data-jpa`, `security`, `test`
   - `io.jsonwebtoken:jjwt` for signed stateless access tokens; production containers require `JWT_SECRET`
   - `mysql-connector-j` (runtime)
   - `org.apache.commons:commons-text:1.13.0` (Jaro-Winkler similarity)
   - `org.apache.commons:commons-math3:3.6.1` (descriptive statistics / Z-score)
   - `org.apache.opennlp:opennlp-tools:2.3.3` (tokenization for hype/NLP checks)
   - `org.jsoup:jsoup:1.18.3` (safe HTML text extraction from allowlisted feeds)
   - Pure HTML5 `<canvas>` chart (zero external CDN assets)
   - In-memory sliding-window rate limiter (10 req/min/IP for login, registration and `/api/analyze`)
   - Public pages never request investor details. Profile-aware analysis and report retrieval require an authenticated Bearer JWT.
5. **Suitability Rubric (Deterministic Java, Educational Only — max 100 points)**:
   - **Fundamentals (up to 30 deducted)**: If missing, 0 deducted and score marked `Partial`. When present:
     - Debt/Equity > 2.0: -10; > 1.0: -5
     - Net Margin < 0%: -10; < 5%: -5
     - Revenue Growth YoY < -10%: -6; < 0%: -3
     - ROE < 5%: -4
   - **Market Activity (up to 35 deducted)**: If < 21 price sessions, 0 deducted and score marked `Partial`.
     - Per suspicious return/volume spike (Z-score >= 2.5 without official announcement within 1 trading day): -10 each (cap -25)
     - Expected (news-backed) spike: 0 deducted (logged as informational evidence)
     - Unchecked spike (feed unavailable): 0 deducted, score marked `Partial`
     - RSI(14) > 75 or < 25: -5
     - ATR(14) / Close > 5%: -5
   - **Promotion Risk (up to 25 deducted)**: If news feeds were unavailable/unchecked, 0 deducted and score marked `Partial`.
     - Per `Promotional Hype` item: -8 (cap -20)
     - Unverified items >= 3: -5
   - **Profile Mismatch (up to 10 deducted)**:
     - Conservative investor + high volatility (ATR/Close > 4% or suspicious spikes > 0): -6
     - Age >= 60 + Aggressive risk tolerance: -4
     - When age or risk tolerance is unset, omit the corresponding profile mismatch trigger.
   - **Lookalike Alert**: Score is omitted (`null`), never computed.
6. **Jaro-Winkler Lookalike Threshold**:
   - Exact normalized name/symbol/CIN match -> `VERIFIED_LISTED` (or `UNLISTED` if company row status is `UNLISTED`).
   - Otherwise highest Jaro-Winkler similarity >= 0.85 against known company name or symbol -> `LOOKALIKE_ALERT`.
   - If company master table is empty / DB unavailable -> `NOT_FOUND` with `dataUnavailable=true` (never reported as `UNLISTED`).
   - Otherwise -> `NOT_FOUND`.
7. **Filename note**: `Assert.md` in source docs contains `# ASSETS.md — Data Sources and Assets`.
