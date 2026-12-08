# Eink-weather（E-Ink 電子紙極簡黑白天氣看板）

專為 **電子紙閱讀器／E-Ink 手機（如海信 Hisense TOUCH / A9 等 Android 裝置）** 打造的純黑白高對比極簡天氣看板 App。無灰霧陰影、零漸層殘影，針對直向與橫向螢幕皆做到**單頁一覽無遺、免上下捲動**。

## 📥 直接下載安裝 APK

- **最新發行版（v1.1.0 / build 2）**：[下載 EinkWeather.apk](https://github.com/ahong717/Eink-weather/raw/main/release/EinkWeather.apk)
- 系統需求：Android 8.0（API 26）以上

---

## ✨ 功能特色

- **純黑白電子紙最佳化排版**：
  - **直向模式**：逐時預報大圖大字 **4 格**顯示 + 未來 3/5/7 天預報 + 精簡環境指標列。
  - **橫向模式**：單頁免捲動整合頂部即時天氣、逐時預報 **8 格雙行排版（含 1.5px 溫度變化折線）**、未來預報與精簡指標。
- **智慧時間對齊與歷史回看**：
  - 逐時預報支援 **1 小時 / 3 小時** 切換，預設頁（`1/N`）自動將**目前所在整點排在第一格**。
  - 保留過往時段不刪除，點擊 `◀` 或右滑可翻回 `0/N` 檢視稍早時段，點擊頁碼一鍵跳回現在。
- **雙氣象資料來源 + 離線快取**：
  - **Open-Meteo**（免 API Key，開箱即用，支援全球城市搜尋）。
  - **中央氣象署 CWA**（支援台灣縣市與鄉鎮市區／3 碼郵遞區號精準預報、天氣警特報，支援從手機檔案 `cwa_api_key.txt` 自動匯入授權碼）。
- **電子書閱讀器級別手勢與顯示控制**：
  - **右側邊緣上下滑動調亮度**：類似靜讀天下手勢，在螢幕最右側上下滑動即可無段調整 `0%–100%` 背光亮度（直向／橫向皆支援，自動記憶）。
  - **螢幕方向鎖定**：支援「自動旋轉／鎖定垂直／鎖定水平」。
  - **更新完成反白閃爍提示**：狀態列置於最底部不推擠版面，更新完成時閃爍 3 次後自動隱藏。
- **常駐保活與防誤關機制**：
  - 主畫面按返回鍵自動縮入背景（`moveTaskToBack`），防止誤觸關閉。
  - 內建可開關的**前景常駐保活服務**與**一鍵申請忽略電池最佳化**。
- **App 內 GitHub 線上更新（OTA）**：
  - 設定內建「檢查 GitHub 更新」，可自動比對本專案 `version.json`（或 GitHub Releases），一鍵下載新版 APK 並喚起系統安裝器覆蓋升級。

---

## 🔄 未來如何修改並發布 App 內線上更新？

App 內的「檢查 GitHub 更新」會自動讀取本倉庫 `main` 分支的 [`version.json`](./version.json) 與 [`release/EinkWeather.apk`](./release/EinkWeather.apk)。未來更新只需 4 步：

1. **修改程式碼並調升版號**：
   - 編輯 `AndroidManifest.xml`，將 `android:versionCode` **加 1**（例如 `2` → `3`），並更新 `android:versionName`（例如 `"1.2.0"`）。
2. **重新編譯簽署 APK**：
   ```powershell
   .\build_apk.ps1
   ```
   > ⚠️ **簽章提醒**：覆蓋升級必須使用**同一把 Keystore 金鑰**簽署（請妥善保存本機簽章檔，勿將私密 `.keystore` 上傳公開倉庫）。
3. **更新 `version.json`**：
   ```json
   {
     "versionCode": 3,
     "versionName": "1.2.0",
     "apkUrl": "https://github.com/ahong717/Eink-weather/raw/main/release/EinkWeather.apk",
     "notes": "本次更新內容說明"
   }
   ```
4. **推送至 GitHub**：
   ```powershell
   git add .
   git commit -m "Release v1.2.0"
   git push origin main
   ```
   推送完成後，打開手機上的 **E-Ink 天氣 → ⚙設定 → 檢查 GitHub 更新**，即可在 App 內一鍵下載並安裝新版！

---

## 📁 專案結構

```text
Eink-weather/
├── AndroidManifest.xml          # Android 權限、Activity、前景服務與 APK 安裝 Provider
├── assets/
│   └── index.html               # E-Ink 黑白高對比前端看板與設定介面
├── res/
│   ├── drawable/ic_launcher.xml # 向量純黑白 App 圖示
│   └── values/styles.xml        # 無標題列亮色主題
├── src/com/eink/weather/
│   └── MainActivity.java        # 原生 WebView 容器、HTTP 橋接、亮度手勢、保活與 OTA 更新器
├── release/
│   └── EinkWeather.apk          # 最新已簽署可安裝 APK
├── build_apk.ps1                # 純 Android SDK (aapt2/javac/d8/zipalign/apksigner) 打包腳本
└── version.json                 # App 內線上更新版本清單
```
