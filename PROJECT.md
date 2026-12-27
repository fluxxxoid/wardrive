# Wardrive

Android-приложение для вар-драйвинга: сбор Wi-Fi и Bluetooth-данных с привязкой
к GPS-треку, карта, тепловая карта сигнала, экспорт данных.

## Стек

- Kotlin, minSdk 26, targetSdk 34, AGP 8.5.2, Gradle 8.7 (Kotlin DSL)
- Room 2.6.1 (KSP) — SQLite
- osmdroid 6.1.18 — карта
- play-services-location 21.3.0 — FusedLocationProvider
- Material3, AppCompat, ViewBinding

## Структура

```
app/src/main/
  AndroidManifest.xml          permissions: location, BT, FGS, internet
  java/com/example/wardrive/
    data/Entities.kt           WifiScan, BleDevice, TrackPoint (@Entity)
    data/WardriveDao.kt        @Dao, suspend funs
    data/WardriveDatabase.kt   Room.databaseBuilder "wardrive.db"
    scan/ScanService.kt        foreground service: wifi scan ~10s, BLE 8s windows,
                               GPS track 1s/2m, dedupe 60s per BSSID/MAC
    export/Exporter.kt         GPX / KML / CSV via SAF CreateDocument
    ui/MainActivity.kt         dashboard: stats, tabs, chart, lists, export
    ui/MapActivity.kt          osmdroid map, Carto Voyager tiles, layers toggles
    ui/BarChartView.kt         custom histogram view (RSSI / speed)
    ui/ScanItem.kt             list row model + adapter, RSSI color coding
    ui/WorldOverlay.kt         bundled offline world map (zoom < 7.5)
    ui/Heatmap.kt              signal heatmap as filled Polygons
  res/layout/                  activity_main, activity_map, item_scan
  res/drawable/                neon buttons/panels, marker icons
  assets/world_map.jpg         offline world raster (~950KB, public domain)
```

## Фичи

- Foreground-сервис: Wi-Fi (SSID, BSSID, RSSI, freq, caps), BLE (MAC, name,
  RSSI, service UUIDs, manufacturer data), GPS track (lat/lon/alt/speed/acc)
- Дедупликация: один и тот же BSSID/MAC пишется не чаще раза в 60 с;
  списки и карта группируют по BSSID/MAC с счётчиком ×N
- Дашборд: счётчики Wi-Fi/BLE/track + дистанция (haversine, км)
- Диаграмма: гистограмма RSSI (Wi-Fi/BLE) и скорости (track)
- Списки: band 2.4G/5G/6G, security WPA2/WPA3/OPEN, svc count, mfr data,
  timestamp, coords; цвет строки по силе сигнала (зелёный/янтарь/красный)
- Карта: Carto Voyager tiles (официальные OSM tiles отдают 403 приложениям),
  маркеры Wi-Fi (синие) / BLE (зелёные) / GPS (синяя точка), трек-полилиния,
  тепловая карта (HEAT), переключатели DOTS/TRACK, офлайн-карта мира
- Экспорт GPX/KML/CSV через системный диалог сохранения

## Сборка

APK собирается GitHub Actions (`.github/workflows/build.yml`) на каждый push
в `main`. Артефакт `wardrive-apk` в Actions → последний run (30 дней).

Подпись: `wardrive.keystore` в корне (PKCS12, пароль `android123`,
alias `wardrive`) — все сборки подписаны одинаково, обновления ставятся
поверх. При смене ключа Android требует удалить приложение.

## Установка на телефон

Скачать `wardrive.apk` из артефакта Actions → `/sdcard/Download` →
установить. Разрешения: геолокация (все время для фона), Bluetooth,
уведомления.

## Известные ограничения

- Android троттлит Wi-Fi сканы в фоне; сервис работает на переднем плане
- BLE требует включённого Bluetooth и разрешения Nearby devices
- Офлайн-слой — только общий вид мира при zoom < 7.5 (без детальных тайлов)
- Точность привязки к координатам = точность GPS в момент скана
