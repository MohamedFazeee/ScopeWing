# ScopeWing

## Financial Due-Diligence & Risk-Analysis Platform for Indian Equities (NSE/BSE)

ScopeWing helps retail investors research Indian listed companies through live market context, company news, and explainable, profile-specific suitability checks.

## Features

- Dynamic NSE/BSE company search and autocomplete
- Authenticated live NSE/BSE quotes, session metrics, and daily candles through Angel One SmartAPI
- Company headlines from Google News RSS
- Personal profile preferences and saved watchlist
- Authenticated per-stock personalised checks comparing saved limits with live Angel One price/volume and available imported fundamentals
- Market overview with indices, sectors, and quote coverage
- Side-by-side comparison of two or three companies
- No sample market values are substituted when live data is unavailable
- Responsive White & Violet interface

## Technology

- Java 17 and Spring Boot
- MySQL 8
- HTML, CSS, and vanilla JavaScript

## Local Setup

### Requirements

- Java 17 or later
- MySQL 8

1. Create the database:

   ```sql
   CREATE DATABASE scopewing CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   ```

   The application initializes its tables on startup.

   For an existing database, apply `database/migrations/V5__add_personalised_check_preferences.sql` before deploying this version. The migration adds optional per-user price, market-cap, P/E, and daily-volume preferences.

2. Set the database environment variables in PowerShell. Use your own local MySQL password; do not add it to source control.

   ```powershell
   $env:DB_USERNAME = "root"
   $env:DB_PASSWORD = "your-local-mysql-password"
   ```

   `DB_URL` defaults to the local `scopewing` database. To override it:

   ```powershell
   $env:DB_URL = "jdbc:mysql://localhost:3306/scopewing?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata"
   ```

   A safe configuration reference is available at `Backend/src/main/resources/application-example.properties`. Spring does not automatically load `.env` files.

3. Start ScopeWing:

   ```powershell
   cd Backend
   .\mvnw.cmd spring-boot:run
   ```

4. Open [http://localhost:8080](http://localhost:8080).

## Disclaimer

ScopeWing is an educational research platform, not a SEBI-registered Investment Adviser or Research Analyst. It does not provide buy, sell, or hold recommendations or guaranteed returns. Verify information with official exchange and regulator sources.
