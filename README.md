# Subtitler — 影片加字幕 Android App

Kotlin + Jetpack Compose + Media3。選影片 → 預覽並在時間點新增字幕 → 匯出燒錄字幕的 MP4（存到 Movies/Subtitler），或匯出 .srt。

用 Android Studio 開啟專案根目錄即可建置（minSdk 29）。

## 自動字幕
使用 Vosk 離線辨識（中文／English）；中文結果自動轉為繁體（逐字轉換）。首次使用需連網下載語音模型（約 40–50 MB），之後可離線。

## 字幕樣式
可設定字體大小、字型（含匯入 .ttf/.otf）、粗體、外框、文字顏色、背景顏色與透明度；預覽與匯出一致，設定會自動儲存、下次開啟沿用。
