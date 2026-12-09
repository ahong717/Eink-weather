# Eink-weather（E-Ink 電子紙極簡黑白天氣看板）

專為 **電子紙閱讀器／E-Ink 手機（如海信 Hisense TOUCH / A9 等 Android 裝置）** 打造的純黑白高對比極簡天氣看板 App。無灰霧陰影、零漸層殘影，支援 **淺色 / 深色模式** 與 **直向 / 橫向雙版面一屏免捲動**。

## 📥 直接下載安裝 APK

- **最新發行版（v1.2.4 / build 8）**：[下載 EinkWeather.apk](https://github.com/ahong717/Eink-weather/raw/main/EinkWeather.apk)（備用路徑：[release/EinkWeather.apk](https://github.com/ahong717/Eink-weather/raw/main/release/EinkWeather.apk)）
- [版本變更紀錄](CHANGELOG.md)
- 系統需求：Android 8.0（API 26）以上

---

## ✨ 功能特色

- **純黑白電子紙最佳化排版**：
  - **直向／橫向響應式版面**：針對 `720×1440 @ 288dpi` 與大尺寸電子書閱讀器最佳化，支援純白底黑字與深色反轉模式。
  - **逐時預報**：一行 6 格、支援手指左右滑動與 `< 1/N >` 切換；目前頁碼點擊跳回現在；在 `1/N` 頁 800ms 內連按兩下 `<` 可回看過去時段 `0/N`。
  - **未來預報**：從明天起顯示資料來源實際提供的天數，含高低溫、天氣圖示與降雨。今天的高低溫與至午夜最高降雨機率集中在首頁上方。
  - **2×3 六宮格精簡指標**：顯示 **AQI、UV、濕度 / 露點、風向 / 風速、今日雨量、日出 / 日沒**（支援自訂順序與個別開關，最後一列自動對齊平分寬度）。
- **三種氣象資料來源 + 統一原生快取**：
  - **Open-Meteo**（免 Key・預設，支援全球城市搜尋）。
  - **MET Norway**（`Locationforecast 2.0`，免 Key，顯示預估雨量 `mm`）。
  - **中央氣象署 CWA OpenData**（選用個人 Key，支援從 `cwa_api_key.txt` 匯入，提供縣市／鄉鎮預報）。
  - **台灣天氣警報**：獨立查詢中央氣象署經民生示警公開平台發布的警報，按首頁所選的地點篩選。亮屏使用 App 時每 10 分鐘查詢，回到 App 若已到期就補查。
  - **欄位來源**：主畫面的溫度、濕度、露點、體感與風使用所選來源的預報資料。目前沒有讀取實體觀測站的流程。三個來源的 AQI 和 UV 優先查詢 Open-Meteo Air Quality；Open-Meteo 本身的 UV 缺值時可改用其每日預報 UV。
  - **CWA 模式的頁面分工**：例如新北市三重區，溫度等現況欄位和逐時預報主要來自鄉鎮資料集 `F-D0047-069`，未來每日預報來自 `F-D0047-071`，首頁天氣描述取縣市 36 小時預報 `F-C0032-001`。最高降雨機率另依鄉鎮資料的起訖時間計算。「今日雨量」在此模式是 Open-Meteo 的每日預報雨量。
  - **來源名稱與時間**：首頁的來源縮寫指選用的主要預報服務，其他欄位仍可來自不同服務。首頁更新時間記錄 App 抓取並存入快取的時間。
  - **工程頁**：在「設定 → 軟體更新與專案」長按版本號 3 秒，查看首頁目前使用的快取資料、欄位來源、資料時段與取得時間，以及警報來源和查詢結果。舊天氣快取缺少來源紀錄時，需等下一次天氣更新。
  - **更新與快取**：有有效快取時，手動更新也受 45 分鐘冷卻限制。設定自動更新後，解鎖或回到前景的重抓門檻是「45 分鐘」與「設定間隔的一半」取較大值；預設 1.5 小時對應 45 分鐘。切換曾查過的地點會先顯示該地點的快取。
- **鄉鎮地點資料與免 GMS 自動定位**：
  - 地點表含 22 縣市的 371 筆地點資料，包括釣魚臺、東沙群島及南沙群島，提供郵遞區號與經緯度。
  - 支援原生網路／IP 定位，無 Google Play 服務的電子書閱讀器亦可正常定位。
- **中英文雙語介面**：
  - 預設跟隨系統語言（`繁體中文` / `English`），亦可於設定頁手動切換。
- **鎖屏同步、桌面小工具與參考連結**：
  - **鎖屏圖檔同步**：自動繪製純黑白鎖屏圖檔 `lockscreen_weather.png` 並透過 `WallpaperManager.FLAG_LOCK` 更新鎖屏桌布。
  - **4×1／2×2／4×2 桌面小工具（Widget）**：顯示天氣圖示、目前溫度和今日高低溫，CWA／Open-Meteo 顯示每日最高降雨機率，MET Norway 顯示今日預估雨量。4×2 加上四個預報時段。點卡片開啟 App，資料隨既有天氣快取更新。
  - **參考網頁與資訊連結**：預設提供中央氣象署潮汐、NCDR 民生示警、地震報告，並支援自訂新增／刪除連結。
- **App 內 GitHub 線上更新（OTA）**：
  - 設定內建「檢查 GitHub 更新」，自動追蹤 `ahong717/Eink-weather` 最新 Release 或 Tag，一鍵下載新版 APK 並喚起系統安裝器升級。

---

## 🔄 發布更新流程

1. 編輯 `AndroidManifest.xml` 調升 `android:versionCode` 與 `android:versionName`。
2. 同步更新 `version.json` 與 `README.md` 版本號。
3. 執行 `build_apk.ps1`，以同一把 Keystore 簽章輸出 `build_out/EinkWeather.apk`。驗證後再更新發布用的 `EinkWeather.apk` 與 `release/EinkWeather.apk`。
4. 推送至 GitHub `main` 分支並建立對應版本 Tag（如 `v1.2.2`）。

---

## 📁 專案結構

```text
Eink-weather/
├── AndroidManifest.xml                      # 權限、Activity、JobService、Widget 與 ApkFileProvider
├── assets/
│   ├── index.html                           # E-Ink 黑白高對比前端看板、設定與中英文雙語介面
│   └── tw_townships.json                    # 郵遞區號、座標與 cwaDatasets 縣市資料集代碼
├── res/                                     # 桌面圖示與 Widget 版面資源
├── src/com/eink/weather/
│   ├── MainActivity.java                    # WebView 容器、JS Bridge、亮度/導覽與 GitHub OTA 更新器
│   ├── WeatherRepository.java               # 統一網路抓取、解析、天文日出計算與 45 分鐘冷卻快取
│   ├── LocationHelper.java                  # 免 GMS 原生網路/IP 定位
│   ├── LockscreenRenderer.java              # 原生 Canvas 純黑白鎖屏繪圖與桌布設定
│   ├── WeatherJobService.java               # JobScheduler 省電背景排程
│   ├── WeatherWidget4x1Provider.java        # 4×1 桌面小工具
│   ├── WeatherWidget4x2Provider.java        # 4×2 桌面小工具
│   ├── WeatherWidget2x2Provider.java        # 2×2 桌面小工具
│   └── ApkFileProvider.java                 # 供系統安裝器讀取更新 APK 的 ContentProvider
├── EinkWeather.apk                          # 最新已簽署可安裝 APK（OTA 下載路徑）
├── release/EinkWeather.apk                  # 最新已簽署可安裝 APK（備用路徑）
└── version.json                             # 版本資訊清單
```
