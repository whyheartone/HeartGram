# HeartGram для Android

Неофициальный клиент Telegram для Android на основе [exteraless](https://github.com/exteraless/exteraless).

## Возможности

- **Анимации**: появление сообщений и дат (стили, скорость, пресеты), плавный набор текста, свечение медиа при просмотре фото и видео.
- **Папки**: три вида (как в Telegram, вкладки, кнопки).
- **Плитки MD3** в списке чатов и в боковом меню с настройкой скругления и зазора.

## Статус

Клиент собирается в GitHub Actions, обновляется по воздуху (OTA) из релизов этого репозитория.
Оригинальный README exteraless: [README.exteraless.md](README.exteraless.md). Дорожная карта: [docs/ROADMAP.md](docs/ROADMAP.md).

Пакет приложения `com.heartgram.messenger`

## Сборка

Основная сборка идёт в GitHub Actions:

- После пуша в `main` и успешных проверок `Build` автоматически собирает APK для `arm64-v8a`. Открой [последний запуск на main](https://github.com/whyheartone/HeartGram/actions/workflows/build.yml?query=branch%3Amain+event%3Apush) и скачай файл в разделе **Artifacts**. Изменения только в Markdown или `docs/` не запускают сборку.
- Для сборки APK на `dev` добавь `[apk]` в сообщение коммита. Можно также запустить `Build` вручную и оставить `compile_only` выключенным.
  Собирается только ARM64. В разделе Artifacts можно сразу скачать файл `.apk`.
- После Beta 21 `release.yml` собирает три APK — `arm64-v8a`, `armeabi-v7a` и `universal`.
  Универсальный APK включает обе архитектуры ARM, а также `x86` и `x86_64`. Обновлятор выбирает подходящий вариант и поддерживает предыдущие выпуски с одним или пятью файлами.
  Релиз запускается вручную через Actions → Release или тегом `v*`. Для проверки без публикации включи «Только собрать и проверить APK».

Нужно локально (если собирать не в CI): JDK 21, Android SDK (platform 37, build-tools 36.0.0), NDK 27.2.12479018,
Python 3.11 (для Chaquopy), `nasm`. Подмодули: `git clone --recurse-submodules --shallow-submodules`.

### Секреты репозитория (Settings → Secrets and variables → Actions)

В репозиторий они не попадают.

| Секрет | Что это |
|--------|---------|
| `HG_LIST_URL` | адрес списка значков HeartGram |
| `HG_SEAL_KEY` | ключ закрытой части списка (64 hex-символа, AES-256-GCM) |
| `RELEASE_KEYSTORE` | ключ подписи, файл `.jks` в base64. **Нужен для обновлений поверх прошлой версии**: случайный отладочный ключ у каждой сборки свой |
| `LOCAL_PROPERTIES` | base64 от файла со строками `KEYSTORE_PASS`, `ALIAS_NAME`, `ALIAS_PASS`, а также (необязательно) `TELEGRAM_APP_ID`, `TELEGRAM_APP_HASH` |


## Благодарности

HeartGram стоит на открытом коде этих проектов. Спасибо авторам:

- [exteraless](https://github.com/exteraless/exteraless) — основа клиента
- [NagramX](https://github.com/risin42/NagramX)
- [exteraGram](https://github.com/exteraSquad/exteraGram)
- [AyuGram](https://github.com/AyuGram/AyuGram4A)
- [Cherrygram](https://github.com/arsLan4k1390/Cherrygram)
- [Dr4iv3rNope / NotSoAndroidAyuGram](https://github.com/Dr4iv3rNope/NotSoAndroidAyuGram)
- [Inugram](https://github.com/teidesu/inugram)
- [Nagram](https://github.com/NextAlone/Nagram)
- [Nekogram](https://github.com/Nekogram/Nekogram)
- [OctoGram](https://github.com/OctoGramApp/OctoGram)
- [DiveGram](https://github.com/Snegovikio/DiveGram-Android)

**Дизайн.** Иконки и оформление, унаследованные от exteraGram, созданы его дизайнером
[@the8055u](https://t.me/the8055u) и студией [@BlueprintDsgn](https://t.me/BlueprintDsgn).
Права на эти материалы принадлежат авторам.
