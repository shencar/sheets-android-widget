# Sheet Widget — Google Sheets Android Widget

An Android home-screen widget that displays data and charts from Google Sheets. Designed for monitoring stock portfolios, financial dashboards, or any tabular data that updates regularly.

## Features

- **Three widget sizes**: Small (2×2), Medium (4×2), Large (4×4) — auto-adapts via responsive layout
- **Auto-detect columns**: Finds Ticker, Price, Change %, P&L, Market Value, etc. by header name
- **Charts**: Line (historical trends), Bar (daily P&L), Pie (allocation) — rendered as bitmaps
- **15-minute auto-refresh** via WorkManager
- **Offline support**: Cached data in Room database
- **Material You**: Dynamic colors on Android 12+
- **Generic**: Works with any spreadsheet layout — all business logic stays in your sheet

## Setup

### 1. Google Cloud Project

1. Go to [Google Cloud Console](https://console.cloud.google.com/)
2. Create a new project (or use an existing one)
3. Enable the **Google Sheets API**:
   - Navigate to **APIs & Services → Library**
   - Search for "Google Sheets API" → **Enable**
4. Enable the **Google Drive API** (used to browse your spreadsheets):
   - In the same Library page, search for "Google Drive API" → **Enable**

### 2. OAuth 2.0 Client ID

1. Go to **APIs & Services → Credentials**
2. Click **Create Credentials → OAuth client ID**
3. Select **Android** as the application type
4. Enter your package name: `com.example.sheetwidget`
5. Get your debug SHA-1 fingerprint:
   ```bash
   **keytool.exe -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android**
   ```
6. Paste the SHA-1 fingerprint
7. Click **Create**

### 3. OAuth Consent Screen

1. Go to **APIs & Services → OAuth consent screen**
2. Select **External** user type
3. Fill in app name, user support email, developer email
4. Add scope: `https://www.googleapis.com/auth/spreadsheets.readonly`
5. Add scope: `https://www.googleapis.com/auth/drive.metadata.readonly`
6. Add your Google account as a test user (while in "Testing" status)
6. Save

### 4. Build & Run

```bash
# Clone and open in Android Studio
# Or build from command line:
./gradlew assembleDebug

# Install on connected device:
./gradlew installDebug
```

### 5. Use the Widget

1. Open the **Sheet Widget** app → Sign in with Google
2. Long-press your home screen → **Widgets** → find **Sheet Widget**
3. Drag it onto your home screen
4. In the configuration screen:
   - Paste your Google Sheets URL (or just the spreadsheet ID)
   - Optionally specify a tab name
   - Choose a chart type (or leave on Auto)
5. Tap **Save & Apply**

The widget will fetch data immediately and then refresh every 15 minutes.

## Spreadsheet Format

The widget auto-detects columns by header name. It works best when your sheet has headers like:

| Ticker | Shares | Avg Price | Cost Basis | Current Price | Change % | Market Value | Daily P&L | Unrealized P&L | % of Net Liq | Price 1M Ago | Price 3M Ago | Price YTD |
|--------|--------|-----------|------------|---------------|----------|--------------|-----------|-----------------|--------------|--------------|--------------|-----------|
| XOM    | 6      | 153.36    | 920.16     | 153.53        | 0.01%    | 921.18       | 0.06      | 1.02            | 1.20%        | 148.45       | 117.76       | 122.65    |

The widget will:
- **Small**: Show total Market Value, Daily P&L, Unrealized P&L
- **Medium**: Show ticker list with Price and Change %
- **Large**: Show full table + chart
- **Charts**: Use historical columns (Price 1M Ago, etc.) for line charts, Daily P&L for bar charts, % of Net Liq for pie charts

You can use any column names — the widget does fuzzy matching on common financial terms.

## Architecture

```
Google Sheet ←→ Sheets API v4 ←→ SheetsRepository (Room cache) ←→ WorkManager (15-min)
                                          ↓
                                  Glance Widget (Compose)
                               Small / Medium / Large sizes
```

- **Kotlin + Jetpack Glance** — Modern Compose-based widget framework
- **Room** — Offline cache for widget data
- **WorkManager** — Reliable periodic background sync
- **Hilt** — Dependency injection
- **Canvas API** — Chart bitmap rendering (no external charting library)

## Project Structure

```
app/src/main/java/com/example/sheetwidget/
├── SheetWidgetApp.kt              # Application class (Hilt + WorkManager init)
├── data/
│   ├── SheetData.kt               # Domain model with column auto-detection
│   ├── SheetDataEntity.kt         # Room entity
│   ├── SheetDataDao.kt            # Room DAO
│   ├── SheetDatabase.kt           # Room database
│   ├── SheetDataConverter.kt      # Domain ↔ Entity converter
│   ├── SheetsRepository.kt        # Google Sheets API + caching
│   └── DataStoreManager.kt        # Preferences (account, widget configs)
├── di/
│   └── AppModule.kt               # Hilt dependency injection
├── ui/
│   ├── MainActivity.kt            # Sign-in + instructions
│   └── WidgetConfigActivity.kt    # Widget configuration screen
├── widget/
│   ├── PortfolioWidget.kt         # Glance widget (all 3 sizes)
│   ├── PortfolioWidgetReceiver.kt # Broadcast receiver
│   └── ChartRenderer.kt           # Canvas-based chart bitmaps
└── worker/
    └── SyncWorker.kt              # Periodic data sync
```

## License

MIT
