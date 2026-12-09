# Eink-weather（E-Ink 電子紙極簡黑白天氣看板）

專為 **電子紙閱讀器／E-Ink 手機（如海信 Hisense TOUCH / A9 等 Android 裝置）** 打造的純黑白高對比極簡天氣看板 App。無灰霧陰影、零漸層殘影，支援 **淺色 / 深色模式** 與 **直向 / 橫向雙版面一屏免捲動**。

## 📥 直接下載安裝 APK

- **最新發行版（v1.2.2 / build 6）**：[下載 EinkWeather.apk](https://github.com/ahong717/Eink-weather/raw/main/EinkWeather.apk)（備用路徑：[release/EinkWeather.apk](https://github.com/ahong717/Eink-weather/raw/main/release/EinkWeather.apk)）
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
  - **Open-Meteo**（免 Key・預設，含 Air Quality AQI/UV 與全球城市搜尋）。
  - **MET Norway**（`Locationforecast 2.0`，免 Key，顯示預估雨量 `mm`）。
  - **中央氣象署 CWA OpenData**（選用個人 Key，支援從 `cwa_api_key.txt` 匯入，含 **NCDR / CWA 颱風與天氣警特報橫幅**，缺值欄位自動由 Open-Meteo 與天文演算法補齊）。
  - **45 分鐘冷卻與智慧快取**：未達 45 分鐘不重複上網更新；切換曾查過的城市優先讀取本機快取，省電省流量。
- **全台 368 鄉鎮與免 GMS 自動定位**：
  - 內建全台 22 縣市 × 368 鄉鎮市區郵遞區號（如 `241`）與經緯度對照表。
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
│   ├── tw_townships.json                    # 全台 368 鄉鎮市區郵遞區號與座標表
│   └── cwa_f_d0047_codes.json               # 22 縣市 CWA F-D0047 代碼對照表
├── res/                                     # 桌面圖示與 Widget 版面資源
├── src/com/eink/weather/
│   ├── MainActivity.java                    # WebView 容器、JS Bridge、亮度/導覽與 GitHub OTA 更新器
│   ├── WeatherRepository.java               # 統一網路抓取、解析、天文日出計算與 45 分鐘冷卻快取
│   ├── LocationHelper.java                  # 免 GMS 原生網路/IP 定位
│   ├── LockscreenRenderer.java              # 原生 Canvas 純黑白鎖屏繪圖與桌布設定
│   ├── WeatherJobService.java               # JobScheduler 省電背景排程
│   ├── WeatherWidget4x1Provider.java        # 4×1 桌面小工具
│   ├── WeatherWidget4x2Provider.java        # 4×2 桌面小工具
│   └── ApkFileProvider.java                 # 供系統安裝器讀取更新 APK 的 ContentProvider
├── EinkWeather.apk                          # 最新已簽署可安裝 APK（OTA 下載路徑）
├── release/EinkWeather.apk                  # 最新已簽署可安裝 APK（備用路徑）
└── version.json                             # 版本資訊清單
```
