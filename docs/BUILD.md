# Сборка Nothing Type

Нужны JDK 17, Android SDK Platform 36 и Build Tools 36.0.0.
Задайте `ANDROID_HOME` или укажите SDK в локальном файле `local.properties`.

В Windows используйте путь без кириллицы, например `C:\dev\nothing-type`.
Откройте эту папку в Android Studio и дождитесь Gradle Sync.

```powershell
.\gradlew.bat testDebugUnitTest :swipe-research:test lintDebug assembleDebug
```

В Linux и macOS ту же команду можно запустить через `bash ./gradlew`.
Первый запуск скачивает зависимости.

APK появится в `app/build/outputs/apk/debug/app-debug.apk`.
В GitHub Actions его можно скачать в артефакте `nothing-type-debug`
после успешного прогона. Для просмотра артефактов нужен вход в GitHub.

<a id="glyph-sync-на-nothing-phone-3"></a>

## Glyph Sync на Phone (3) и Phone (4a) Pro

Для локальной проверки скачайте [Glyph Matrix SDK 2.0](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/blob/999b1143a6bff0dd79db11d21b92c15c56a346b1/glyph-matrix-sdk-2.0.aar) у Nothing и ознакомьтесь с [его лицензией](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/blob/999b1143a6bff0dd79db11d21b92c15c56a346b1/LICENSE.md). Укажите путь к AAR при сборке.

```powershell
.\gradlew.bat "-PglyphMatrixSdk=D:\sdk\glyph-matrix-sdk-2.0.aar" assembleDebug
```

После установки откройте вкладку Glyph, включите Glyph Sync и нажмите букву или цифру в поле «Проверить ввод». Режим «Буквы и цифры» выводит последний символ с «Искрами». Режим «Анимация» показывает один из шести эффектов без текста. «Каретка» реагирует на Enter. Кнопки под превью проигрывают выбранный эффект на экране. Ползунок яркости также регулирует заднюю матрицу при наборе. По умолчанию «Авто» выбирает экранный предпросмотр для обнаруженной модели. Кнопки Phone (3) и Phone (4a) Pro позволяют сравнить матрицы 25×25 и 13×13. Физическую модель для вывода кадров клавиатура определяет автоматически. Вывод на заднюю матрицу доступен в локальной сборке с SDK. Обычная сборка включает тумблер, оба режима экранного предпросмотра и поле для набора. Для обновления поверх релиза соберите локальный APK с тем же ключом владельца. Для автоматической проверки на подключённом Nothing Phone соберите и установите также `assembleDebugAndroidTest`, затем запустите:

```powershell
adb shell am instrument -w -e glyph_sync_probe true dev.nothingtype.testing/dev.nothingtype.testing.EditorSmokeInstrumentation
```

### Nothing Type Glyph для установки рядом с релизом

Проверенная на Nothing Phone (3) версия 1.1.0 собирается из [исходников v1.1.0](https://github.com/CVRSPOTTED/nothing-type/tree/v1.1.0). Скачайте SDK по ссылке выше и укажите путь к нему. Публичное распространение SDK ограничено пунктом 2.1(c) его лицензии, поэтому сборка с ним доступна из исходников.

```powershell
.\gradlew.bat "-PglyphMatrixSdk=D:\sdk\glyph-matrix-sdk-2.0.aar" -PstandaloneGlyph=true assembleDebug
```

Итоговый файл находится в `app/build/outputs/apk/debug/app-debug.apk`. Установите APK, выберите **Nothing Type Glyph** как клавиатуру Android и включите **Glyph Sync** на вкладке **Glyph**. Сборку можно установить рядом с обычной Nothing Type. У неё отдельные настройки.

### Локальный APK с подписью владельца

```powershell
.\scripts\build-release.ps1 -Keystore 'D:\signing\nothing-type-release.jks' -Alias 'release' -GlyphMatrixSdk 'D:\sdk\glyph-matrix-sdk-2.0.aar'
```

Укажите свой путь и alias ключа предыдущего релиза. Скрипт запрашивает пароли в терминале и сохраняет файл с суффиксом `-glyph-local.apk`. Для вывода на телефон также требуется поддержка SDK со стороны Nothing OS. Стандартная сборка `assembleRelease` использует вариант без SDK.

## Структура

| Папка | Содержимое |
| --- | --- |
| `app/src/main/java/dev/nothingtype/app` | Экраны приложения |
| `app/src/main/java/dev/nothingtype/ime` | Служба ввода и диктовка |
| `app/src/main/java/dev/nothingtype/keyboard` | Клавиатура, раскладки и подсказки |
| `app/src/main/java/dev/nothingtype/settings` | Параметры и шрифты |
| `app/src/main/java/dev/nothingtype/ui` | Общие элементы и обработка касаний |
| `app/src/test` | Тесты JVM и Robolectric |
| `app/src/androidTest` | Проверки на Android |
| `swipe-research` | Экспериментальный свайп-декодер |
| `docs` | Проверки, аудит и выпуск |
| `fastlane`, `fdroid` | Метаданные публикации |

Начиная с 0.6.1 идентификатор Android — `dev.nothingtype.keyboard`. Пакеты кода — `dev.nothingtype`. Android считает это отдельным приложением: старые настройки и выбор клавиатуры автоматически не переносятся.

[Проверка на устройстве](TESTING.md) · [Подпись релиза](RELEASE.md) · [Аудит готовности](ANDROID_QUALITY_AUDIT.md)

Для текущей Windows-машины рабочий проект находится в D:\Projects\NothingType; JDK 17 — в D:\DevTools\jdk-17. Папки .idea и .gradle с местными путями не входят в Git. Новые модули: ime/EditorDeletion — графемы, ime/DictationController — жизненный цикл диктовки, keyboard/DictionaryRepository — фоновая загрузка словарей.
