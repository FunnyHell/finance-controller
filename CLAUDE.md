# CLAUDE.md — Finance Controller

## 1. Обзор проекта и архитектура
Оффлайн-приложение для учёта личных финансов в стиле **Samsung One UI** с адаптивным интерфейсом под смартфон (**Galaxy A52** — быстрый ввод, виджеты) и планшет (**Galaxy Tab S6 Lite** — аналитика, интерактивная диаграмма Сэнки на нативном Canvas).

* **Стек:** Kotlin, Jetpack Compose, Clean Architecture + MVI.
* **Хранилище:** Room / SQLite с шифрованием **SQLCipher** (оффлайн-first; облако — только необязательный собственный сервер `:server`, данные шифруются на устройстве).
* **Ключевые модули:**
  * Расчёт дневного лимита **«Safe-to-Spend»**.
  * Локальная **Wi-Fi P2P-синхронизация** между устройствами в обход VPN.
  * Диаграмма Сэнки (кривые Безье на Canvas).
  * Экспорт данных в Markdown / Obsidian.

### Карта модулей (фактическое состояние)
| Модуль | Что внутри |
| --- | --- |
| `:core:domain` | Чистый Kotlin: модели, контракты репозиториев, движки (`SafeToSpendCalculator`, `RunwayEngine`, `DebtSimulator`, `Schedule`), use case'ы (`usecase/*`), HLC, парсер банковских уведомлений, граф/раскладка Сэнки, `MarkdownExporter`. Здесь живут почти все unit-тесты. |
| `:core:database` | Room-сущности, DAO, миграции (`SeedData.MIGRATION_x_y` в `FinanceDatabase.kt`), SQLCipher (`SupportOpenHelperFactory`), пароль БД завёрнут ключом Android KeyStore. Тесты миграций — Robolectric (`src/test`). |
| `:core:data` | Реализации репозиториев, штамп HLC на каждую запись, `RoomSyncStore` (LWW-слияние по HLC, список синхронизируемых таблиц). |
| `:core:network` | Wi-Fi P2P-синхронизация: привязка сокетов к Wi-Fi (`WifiNetworkBinder`, обход VPN), mDNS/UDP-поиск, Ktor-сервер, AES-256-GCM. |
| `:core:designsystem` | Тема One UI (`OneUi`, squircle-формы), компоненты (`OneUiCard`, `PillButton`, `SelectableChip`, `StatusPill`, `SwitchRow`), базовый `MviViewModel`, **все UI-строки** (`values`, `values-ru`). |
| `:feature:*` | `transactions` (быстрый ввод, формы), `sankey` (Canvas), `planning` (Главная, План, долги, аудит, экспорт), `widgets` (Glance, плитка, уведомления, напоминания). |
| `:server` | JVM-сервер облачной синхронизации (Ktor + SQLite): ретранслятор строк LWW по HLC, payload — шифротекст. Docker-образ `ghcr.io/funnyhell/finance-controller-server`, развёртывание — `deploy/kit`. |
| `:app` | Адаптивная оболочка `AppShell`: bottom bar на телефоне, rail + master-detail на планшете. |

### Ключевые потоки
* **MVI:** `MviViewModel<State, Intent, Effect>`; UI шлёт `Intent`, VM вызывает use case, состояние собирается из `Flow` репозиториев.
* **Safe-to-Spend:** `(ликвидный баланс − обязательства до следующего дохода) / дни до дохода`. Мои долги со сроком (в основной валюте) попадают в обязательства через `Loans.asObligations`.
* **Синхронизация:** каждая строка несёт HLC и флаг `is_deleted` (надгробия). Новая таблица синхронизируется добавлением строки `Table(...)` в `RoomSyncStore.tables`; сущность должна быть `@Serializable` и `SyncedEntity`.
* **Экспорт:** `MarkdownExporter.export(summary, zone, date, currency)` → заметка Obsidian (YAML frontmatter для Dataview + таблицы).

## 2. Правила разработки и качества кода
* **Язык:** Все комментарии в коде, коммиты (либо Conventional Commits с русским описанием), UI-строки и документация — на русском языке.
* **Полнота кода:** Никаких заглушек (`TODO`, `FIXME`, `// остальной код без изменений`). Любая фича реализуется от уровня БД/миграций до UI и синхронизации полностью.
* **Миграции БД:** При изменении схемы Room/SQLCipher обязательно писать корректную миграцию без потери существующих пользовательских данных и проверять её тестами.
* **Стиль UI:** Строго придерживаться существующей дизайн-системы One UI (скругления карточек, отступы, адаптивность под portrait-телефон и landscape/split-screen планшет).

## 3. Единый стандарт Git и CI/CD (GitHub Actions)
Во всём репозитории поддерживается единый процесс разработки и сборки:
1. **Ветки:**
   * `main` — стабильная релизная ветка. Прямые пуши без проверки запрещены.
   * `dev` (или рабочая ветка фичи, например `feat/debts-loans`) — ветка для разработки и прогона тестов.
   * Все лишние/устаревшие ветки с готовыми билдами или дублирующей логикой должны быть вычищены и приведены к этой схеме.
2. **Процесс релиза:**
   * Разработка и отладка ведутся в рабочей ветке → прогон unit/instrumented-тестов и локальной сборки (`./gradlew test assembleDebug` / `assembleRelease`) → при успешном прохождении выполняется merge в `main`.
3. **GitHub Actions (`.github/workflows/build.yml`):**
   * **На PR / push в рабочую ветку:** запуск unit-тестов и проверка сборки.
   * **При merge / push в `main`:** автоматическая сборка подписанного/релизного APK, генерация тега/версии и публикация готового `.apk` артефакта в **GitHub Releases** (без создания отдельных веток под артефакты).

### Как это устроено сейчас
* Один workflow `.github/workflows/build.yml`: job `test` (unit-тесты `:core:domain:test testDebugUnitTest` + `assembleDebug`) на любой push в `main`/`dev`/`feat/**`/`fix/**` и на PR; job `release` только на push в `main`; job `server-image` после релиза публикует Docker-образ сервера в ghcr.io (`latest` + тег версии) и прикладывает к релизу `finance-controller-server-<тег>.tar.gz` (образ для docker load) и `finance-controller-server-kit-<тег>.tar.gz` (комплект сервера); job `device` (эмулятор телефона и планшета) — на PR и вручную.
* Релиз: тег `v<app.versionName>-<номер сборки>`, файл `finance-controller-<тег>.apk` в GitHub Releases. Базовая версия — `app.versionName` в `gradle.properties`, `versionCode` = `GITHUB_RUN_NUMBER`.
* **Подпись:** секреты `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (старые `SIGNING_*` тоже принимаются). Без них job `release` падает намеренно: APK с временным ключом не встанет поверх установленного. Локально ключ берётся из `~/.android-keys/finance-controller-release.properties`. Файлы `*.jks`/`*.keystore` в git не коммитятся.
* Локальная проверка перед merge: `./gradlew :core:domain:test testDebugUnitTest :app:assembleDebug :app:assembleRelease`.

### Облачная синхронизация
* Клиент: `CloudSync` (`:core:network`) — тот же ключ сопряжения, что и Wi-Fi; хранилище на сервере = SHA-256(ключ), payload строк шифруется AES-256-GCM на устройстве, сервер видит только table/id/hlc/deleted. Адрес сервера — «Ещё» › Синхронизация. Курсор — серверный `seq`, хранится в `sync_cursors`.
* Сервер: `POST /v1/sync` (Bearer = id хранилища), `GET /health`, `GET /version`; переменные `PORT`, `DATA_DIR`, `MAX_VAULTS`, `MAX_ROWS_PER_VAULT`. Протокол — `server/.../Protocol.kt` и `CloudSync.kt`, менять согласованно.
* Транспорт: обычный HTTP без сертификатов, `http://<публичный IP>:8084` (решение владельца; идентификатор хранилища идёт открытым текстом, строки зашифрованы на устройстве). Приложение принимает `http://IP:порт` (`CloudSync.normalizeUrl`, `network_security_config.xml`). Шлюза nginx/certbot, режимов IP/домена, `HTTPS_PORT`, `ACME_DIR` и порта 80 больше нет. Порты проектов на одной машине: Finance 8084, Daymark 8083.
* Комплект сервера: `deploy/kit` (`docker-compose.yml`, `setup.sh`, `.env`, `README.txt`), `python3 tools/make_server_kit.py` собирает `finance-controller-server-kit-<версия>.tar.gz`, он прикладывается к релизу (job `server-image`). Установка на сервере — распаковать и `bash setup.sh`, без аргументов и вопросов; скрипт ставит Docker, приводит старый `.env` (PUBLIC_HOST, BIND_ADDRESS=127.0.0.1, TRUST_PROXY) к новому виду, удаляет `~/edge-gateway`, печатает адрес с публичным IP и порт для проброса. Устроен так же, как у daymark и yearbook: менять согласованно. Пакет GHCR должен быть публичным: токен скрипт не спрашивает. Не добавлять `env_file` в compose: `PORT` из `.env` попал бы в контейнер и сломал проброс на 8080.
* Автообновление: `deploy/kit/docker-compose.yml` содержит контейнер-updater, раз в 5 минут тянет `latest` из ghcr.io (образ появляется только после релиза из `main`).

## 4. Спецификация модуля: Займы и долги (Debts & Loans)
Функционал учёта личных долгов (я дал в долг / я взял в долг):
* **Сущность долга:**
  * Тип: `LENT` (я дал взаймы — мне должны) / `BORROWED` (я занял — я должен).
  * Контрагент (имя человека/организации, опционально заметка/контакт).
  * Сумма, валюта, дата выдачи/получения, **срок возврата (due date)**.
  * Статус: активен, частично погашен (история частичных возвратов), закрыт, просрочен.
* **Интеграция с остальной системой:**
  * При создании/погашении долга опционально создавать связанную транзакцию в основном балансе (чтобы корректно двигались реальные деньги на счетах и пересчитывался «Safe-to-Spend» с учётом предстоящих обязательных возвратов).
  * Включение сущностей долгов и истории их погашений в **Wi-Fi P2P-синхронизацию** и **экспорт в Markdown/Obsidian**.
  * Локальные уведомления (WorkManager / AlarmManager) о приближении даты возврата.
* **UI в стиле One UI:**
  * Отдельный раздел/вкладка «Долги и займы» с разделением на «Мне должны» и «Я должен», визуальными индикаторами прогресса возврата и подсветкой просроченных/близких дедлайнов.

### Реализация (версия БД 7)
* Домен: `Loan` (+ `contact`, `currency`, `repayments`), `LoanRepayment`, `LoanStatus` (вычисляется: `ACTIVE`, `PARTIALLY_REPAID`, `OVERDUE`, `CLOSED`), `Loans` (обязательства, итоги, сортировка, даты напоминаний), use case'ы `SaveLoanUseCase`, `RecordLoanRepaymentUseCase`, `DeleteLoanRepaymentUseCase`.
* БД: таблицы `loans` и `loan_repayments`. Проведённый возврат ссылается на операцию (`transactionId`); сумма берётся из операции, удаление операции убирает возврат (см. `LoanRepaymentDao.observeActive`).
* Деньги по долгам — типы операций `LOAN_IN`/`LOAN_OUT`: не доход и не расход, но двигают баланс счёта.
* Долг в иной валюте не проводится по счетам и не резервируется в Safe-to-Spend (курса оффлайн нет).
* Напоминания: `LoanReminderScheduler` (WorkManager) — за 3 дня и в день срока, 10:00.
* UI: вкладка «Долги и займы» в «Плане» (телефон) и отдельная вкладка детальной панели планшета (`LoansPane`, две колонки при ширине ≥ 560 dp).

## 5. История изменений и грабли (Lessons Learned)
*(Раздел автоматически пополняется агентом при обнаружении багов, нюансов сборки или изменении архитектуры).*

* **2026-12-10 — аудит веток.** Наработки по займам лежали в неслитой ветке `claude/widgets-payments-improvements-6t90pm` (на 10 коммитов впереди `main`), а CI публиковал APK в отдельную ветку `ci-output`. Ветка влита в `main`, `ci-output` удалена, публикация переведена на GitHub Releases.
* **Прокси при локальной сборке.** На машине разработчика интернет идёт через HTTP-прокси `127.0.0.1:10809`; Gradle не читает `HTTPS_PROXY`, поэтому прокси передаётся флагами `-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=10809` (и `http.*`). `core/database` пробрасывает эти свойства в JVM тестов — Robolectric скачивает `android-all`.
* **Room и DEFAULT.** Для `ALTER TABLE ... ADD COLUMN x TEXT NOT NULL DEFAULT ''` в сущности обязателен `@ColumnInfo(defaultValue = "''")` (SQL-литерал), иначе валидация схемы после миграции падает.
* **Миграции с переносом данных и синхронизация.** Строки, созданные миграцией, должны получать детерминированные id и HLC (например, из исходной строки), чтобы два устройства после обновления не наплодили дубликатов.
* **Тесты миграций.** `core/database/src/test/.../MigrationTest.kt`: схема старой версии создаётся вручную (DDL копируется из `FinanceDatabase_Impl` прежней версии), затем Room открывает БД с миграцией и сам сверяет схему.
* **Версии GitHub Actions (2026-12-10).** Все actions переведены на версии с Node.js 24 (`checkout@v7`, `setup-java@v6`, `upload-artifact@v7`, `download-artifact@v8`, `action-gh-release@v3`). `gradle/actions/setup-gradle` намеренно держится на `@v5`: в v6 кэширование вынесено в проприетарный компонент, и обновление означает принятие Terms of Use Gradle — решение владельца репозитория.
* **gh на Windows.** GitHub CLI стоит в `C:\Program Files\GitHub CLI\gh.exe`; в оболочках, открытых до установки, его нет в PATH — вызывать по полному пути или перезапустить терминал.
