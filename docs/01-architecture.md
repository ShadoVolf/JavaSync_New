# Архитектура

## Пакеты и состав

```
src/
├── javasync2/                — ядро клиента
│   ├── JavaSync2.java        — main(): конфиг → сервер → ID → опции → циклы → web
│   ├── SyncController.java   — старт/остановка/перезапуск циклов (Timer-задач)
│   ├── Sync.java             — абстрактный базовый класс цикла (ID, сервер, опции)
│   ├── SyncFiles.java        — цикл файлов измерений (.mdb/.qcc по фильтру)
│   ├── Runs_Sync.java        — цикл Run-файлов (Current*.mdb / TTSProduction.mdb)
│   ├── syncSetupFiles.java   — цикл набора файлов установки и калибровок
│   ├── ScreenShotSync.java   — цикл скриншотов: анализ + отправка + контроль температур
│   ├── W2200ScreenAnalyzer.java    — разбор экрана W2200 (индикаторы, поля, диалоги)
│   ├── KH7700ScreenAnalyzer.java   — разбор экрана KH7700 (Abort, титул, Process end)
│   ├── TTSScreenAnalyzer.java       — разбор экрана TTS-100 (титул, статус-боксы)
│   ├── W5250ScreenAnalyzer.java     — разбор экрана W-5250S (футер, статус-бар)
│   ├── W2200ShotSync / KH7700ShotSync / TTSShotSync / W5250ShotSync
│   │                         — отправка статуса/скриншота/чата для своего типа
│   ├── OptionsSync.java      — активный сервер, кэш опций, конфиг
│   ├── ServerSelect.java     — выбор активного сервера (ListServers/TestServer)
│   ├── ServletCom.java       — HTTP-обмен с сервлетами (Java-сериализация)
│   ├── utyl.java             — утилиты: getID, LoadOptions, SendError, каталоги…
│   ├── LocalRegSettings.java — чтение/запись RegSettings.json
│   ├── LocalFileSearch / FileNameFilter / FileMask / FilesRead — поиск и фильтры
│   ├── CompressFile.java     — zip (локальный архив)
│   ├── Excel.java / CSV.java / TableList.java / ColumnComparator.java — выгрузки
│   └── Connection / ServerSettings / ClassConstants / ConsoleColors / Color —
│                              — служебные
├── web/                      — встроенный web-интерфейс (com.sun.net.httpserver)
│   ├── WebServer.java        — HTTP-сервер, порт WebPort (по умолчанию 8080)
│   ├── WebRoutes.java        — маршрутизация запросов
│   ├── WebHandlers.java      — страницы (генерация HTML)
│   ├── WebAuth.java          — вход: через сервер или локальный, cookie-сессии
│   ├── WebSessions.java      — HttpOnly-cookie 12 ч, лимит попыток 8/мин
│   ├── WebFileTransfer.java  — скачивание/загрузка файлов
│   ├── WebSetupFiles.java    — страница файлов набора установки
│   ├── WebSettings.java      — страница настроек (POST → UpdateOptions)
│   ├── WebStatus.java        — журнал (в памяти, 500 строк)
│   ├── WebMonitor.java       — монитор состояния для API
│   └── WebDevMain.java       — запуск web-интерфейса БЕЗ циклов клиента (IDE)
├── Options/                  — Operation, ServerList (обёртки опций/списка серверов)
├── Servers/Apps/             — Connect / Send / Operations: встроенный аналог
│                              ConnectUtils.jar (таймауты соединения/чтения)
└── test/ + src/web/*Test*    — самопроверки (см. 07-build-and-tests.md)
```

## Запуск (JavaSync2.main)

1. Чтение `Sync.config` (Equipment, Serial#, серверы, web-ключи).
   Серийный номер не задан — программа завершается с сообщением.
2. Выбор активного сервера приложений (`ServerSelect`): из конфига
   (`Application_Server_Main` / `Application_Server_Reserv`), проверка
   `TestServer`; ListServers по IP.
3. `utyl.getID`: запрос `getProgramID` по Serial+IP; при новом IP —
   регистрация `RegProgramID` и запись **локальных** настроек в БД вместо
   шаблона (приоритет локальной машины). Результат — `RegSettings.json`
   (ID + опции, локальный кэш на случай недоступности сервера).
4. Загрузка опций `LoadOptions` (таблица program_options на сервере),
   вывод `Setup_M_Type` (тип настроек), создание отсутствующих каталогов
   (`utyl.ensureOptionDirectories`).
5. `SyncController.start` — циклы (см. 02-sync-cycles.md).
6. `WebServer.start` — web-интерфейс (`WebEnabled=1`).

`SyncController.restart()` — остановка циклов, перечитывание опций
(`ForceLoadOptions`) и запуск заново: так web-интерфейс применяет
изменённые настройки без перезапуска программы.

## Потоки

- **main** — инициализация, затем живёт в web-сервере.
- **Timer-потоки циклов** — SyncFiles / Runs_Sync / syncSetupFiles /
  ScreenShotSync (по одному Timer на цикл; итерации последовательны,
  у ScreenShotSync есть блокировка `SCREEN_LOCK` от наложения).
- **setup-sync-deferred** — поток-демон: ждёт полной загрузки
  web-интерфейса (`WebServer.loadCompleted`) и только потом создаёт
  таймер цикла файлов установки (дедлайн 60 с, свойство
  `javasync.setup.webwait.ms`). Отмена — по эпохе запуска `setupEpoch`.
- **com.sun.net.httpserver** — потоки web-интерфейса; читают
  volatile-поля циклов (последнее состояние камер, скриншоты, журнал).
- **startResolveAsync** — фоновый выбор активного сервера для страниц
  входа (рендер не ждёт сеть).

Обмен между потоками — через volatile-поля и синхронизированный журнал
(WebStatus): цикл пишет снимок состояния, web-страницы только читают.

## Отказоустойчивость

- Отключения сервера: циклы продолжаются, ошибки пишутся в журнал;
  `BlackHoleTimeoutTest` гарантирует, что «зависший» сервер не вешает
  клиент (`appserver.readTimeout`, по умолчанию встроенные таймауты).
- Недоступность экрана (AWT headless): `reportCaptureProblem` — не чаще
  раза в час.
- `AccidentTimer` (сторож цикла SyncFiles) — ЗАКОММЕНТИРОВАН, не
  используется.

## Совместимость

- Java 1.6 (class version 50): сборка только ECJ 3.33
  `-source 1.6 -target 1.6` — javac новых JDK даёт class 52+,
  коммитить такие классы нельзя (см. 07-build-and-tests.md).
- Внешние jar в `lib/` — в рантайме нужны commons-io, commons-codec,
  commons-logging, jna (и poi для Excel-выгрузки); сами классы
  `Servers/Apps/*` встроены в JavaSync2.jar (ConnectUtils.jar в сборке
  НЕ участвует — JarStandaloneSmokeTest проверяет запуск без него).
