# Quartz — Управление ПК с Android-телефона

Нативный клиент-сервер для управления Windows-компьютером с телефона по локальной сети Wi-Fi:
- **Windows Host**: C# (.NET 10, WinForms + System Tray, Win32 `SendInput`, кристальная иконка `quartz.ico`)
- **Android Client**: Native Kotlin (AGP 9.4.1 / Gradle 9.8.2, кастомный multi-touch тачпад, адаптивная кристальная иконка)
- **Автообновления**: встроенный загрузчик обновлений из **GitHub Releases** на Windows и Android
- **Протокол**: автопоиск в LAN (`UDP 45678`), надёжный канал управления с PIN-кодом (`TCP 45679`), бинарный low-latency канал (`UDP 45680`). Подробности в [PROTOCOL.md](PROTOCOL.md).

## Дорожная карта

- [x] **Этап 1 + Ребрендинг Quartz**: Протокол, автопоиск по Wi-Fi, авторизация по PIN, Windows-сервер в трее, Android-клиент с тачпадом/курсором, иконка кристалла Quartz, встроенный автообновлятор через GitHub Releases.
- [x] **Этап 2 (`v0.2.0`)**: Вкладка **Клавиатура** (live-ввод RU/EN/свайп с системной клавиатуры, залипающие модификаторы `Ctrl`/`Alt`/`Shift`/`Win`, горячие клавиши, стрелки, `F1–F12`) + вкладка **Мультимедиа** (Play/Pause, треки, перемотка, громкость с удержанием, Mute, плеер и блокировка ПК).
- [ ] **Этап 3 (Финал)**: **Игровой контроллер** — виртуальный Xbox 360 через драйвер **ViGEmBus** (`Nefarius.ViGEm.Client`) + запасной режим эмуляции клавиатуры/мыши, альбомный multi-touch геймпад на Android.

## Быстрый старт

1. **Запустите сервер на ПК**:
   Откройте `dist/windows/Quartz.exe`.
   При первом запуске разрешите доступ в **Брандмауэре Windows** для частной сети (`45678/UDP`, `45679/TCP`, `45680/UDP`).
2. **Установите приложение на Android**:
   Скопируйте `dist/Quartz-debug.apk` на телефон и установите, или через ADB:
   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r "C:\Users\glaz1\.gemini\antigravity\scratch\Quartz\dist\Quartz-debug.apk"
   ```
3. **Подключитесь**:
   Нажмите на верхнюю строку статуса в **Quartz** — ПК найдётся автоматически в вашей Wi-Fi сети; введите 4-значный PIN с экрана ПК.

## Автоматические обновления через GitHub Releases (`Antahato/Quartz`)

Репозиторий `Antahato/Quartz` уже прописан по умолчанию в обеих версиях приложения.

Чтобы выпустить новую версию:
```powershell
.\release.ps1 -Version "0.3.0" -Notes "Описание изменений" -Publish
```
Скрипт автоматически:
1. Соберёт `Quartz.exe` (Release), прогонит все автотесты и упакует `dist/release/Quartz-windows.zip`.
2. Соберёт подписанный постоянным ключом `dist/release/Quartz-android.apk`.
3. Опубликует релиз `v0.3.0` на GitHub Releases, после чего приложения на ПК и Android сами предложат обновиться.

## Сборка и тесты

```powershell
# Сборка Windows-сервера (Release)
dotnet build windows\Quartz.Windows.csproj -c Release

# Автотесты протокола и GitHub-обновлятора (29 тестов)
dotnet run --project windows-tests\Quartz.Tests.csproj

# Сборка Android APK
cd android
.\gradlew.bat assembleDebug
```
