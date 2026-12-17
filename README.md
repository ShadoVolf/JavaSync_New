# JavaSync — ветка `web2-advanced-java17` (web-интерфейс v2, Java 17)

Клиент синхронизации файлов измерений (W2200 / KH2200 / KH7700) с полноценным
web-интерфейсом по образцу TCH2200. Реализация — стандартная библиотека Java 17
(`com.sun.net.httpserver` + records, switch-выражения, text blocks, var),
без внешних зависимостей. Ветка построена поверх `web-advanced-java17`.

## Что нового относительно `web-advanced-java17`

0. **Журнал без потерь**: каждое событие, кроме кольцевого буфера в памяти
   (500), дозаписывается в локальный файл `web_journal.log` в рабочем
   каталоге; при старте последние 200 строк подгружаются и видны на
   странице «Журнал» — события переживают перезапуск. В отличие от
   почтового лога TCH2200, где при ошибке SMTP (например `535 5.7.8
   Authentication credentials invalid`) событие теряется, локальная
   дозапись не зависит от внешних сервисов; при недоступности диска
   событие остаётся в памяти.
1. **Страница «Сервер»** — выбранный сервер синхронизации (IP:порт, время
   доступа, состояние), таблица всех серверов приложений (онлайн/офлайн,
   активный, AccessTime) и **лог подключения к серверу** (события уровня
   `SERVER`: получение списка серверов, выбор сервера, смена сервера) —
   обновляется fetch(`/api/server`) каждые 10 с.
2. **Ресурсы ПК и процесса** на Обзоре (обновление каждые 10 с): CPU системы и
   процесса JavaSync2 (`com.sun.management.OperatingSystemMXBean`), ядра, load
   average, RAM системы (занято/всего), куча JVM (использовано/макс/процент),
   диски (каталог станции + все корни: свободно/всего/занято%), ОС/Java/PID.
   IP текущего ПК — в шапке состояния.
3. **Страница «Настройки»** — все опции программы (из `Program_Options_Service`)
   с редактированием для Администратора; **сохранение в MySQL на сервере Main**
   тем же протоколом, что и обновление с локального файла: POST
   `/settings/save` → `utyl.UpdateOptions` → сервлет `/Main/Programs`
   (Command=`UpdateOptions`, таблица `program_options_service`); после
   сохранения — `ForceLoadOptions` и кнопка «Синхронизировать сейчас» /
   перезапуск клиента для применения (интервал, каталоги, фильтры).
   Оператор ПСИ видит значения без правки (403 на сохранение).
4. **Тёмная/светлая тема**: CSS-переменные + `[data-theme]`, переключатель «◐ тема»
   в topbar, выбор хранится в `localStorage` браузера.

## Страницы

| Страница | Содержимое |
|----------|-----------|
| Обзор | карточки (очередь, отправлено/ошибки/циклы, uptime, CPU), состояние синхронизации (выбранный сервер, последний файл), **ресурсы ПК и процесса**, последние события; админ: «Синхронизировать сейчас» |
| Сервер | выбранный сервер, таблица серверов (online/active/access time), лог подключения |
| Файлы | 5 каталогов клиента, фильтр, пагинация, сводка, CSV-экспорт |
| Настройки | все опции: редактирование (админ) / просмотр (оператор), сохранение в MySQL, перезапуск синхронизации |
| Конфигурация | Sync.config + локальные опции + каталоги |
| Журнал | 500 событий (память + дозапись в `web_journal.log`, хвост 200 при старте), фильтры уровень/текст, бейджи |

Вход: `admin/admin` (Администратор), `operator/operator` (Оператор ПСИ);
SHA-256, HttpOnly-cookie 12 ч. JSON API: `/api/health`, `/api/status`
(+monitor), `/api/server`. Включение: `WebEnabled=1`, `WebPort=8080`.

## Сохранение настроек в MySQL

Протокол (совпадает с обновлением из `RegPaths.info`):

```
web /settings/save (POST opt_<Parametr>=<Value>)
  → utyl.UpdateOptions(ID, [{Parametr,Value}...])
  → сервлет /Main/Programs  Command="UpdateOptions"
  → MySQL program_options_service (update/insert по ID+Parametr)
```

Серверная часть уже есть в Main (ветка `fix_false_write_error`,
`servlets.programs.Servlet.Ajax.Programs`) — изменений на сервере не требуется.

## Состав кода

`src/web/`: `WebServer`, `WebRouter` (маршруты + monitor JSON), `WebPages`
(HTML text blocks), `WebSessions`, `WebStatus`, `WebUtil`, `Css` (темы),
`WebMonitor` (ресурсы ПК/процесса), `WebSettings` (опции + MySQL + серверы),
`WebSmokeTest` (46 проверок). Плюс `javasync2/WebHooks.java`.

Интеграция: `JavaSync2.main()` пишет лог подключения (SERVER-события),
заполняет STATUS, стартует `WebServer`; `SyncFiles` — хуки статистики/файлов.

## Smoke-тест

```bash
javac --release 17 -encoding UTF-8 -cp "lib/*" -d build/classes \
    src/javasync2/*.java src/web/*.java
java -cp "build/classes:lib/*" web.WebSmokeTest
```

46 проверок: health/redirect/401, вход admin/operator, неверный пароль,
все страницы (включая Сервер/Настройки/Ресурсы), CSV, фильтры журнала,
`/api/status` с monitor, `/api/server`, 403 для оператора (sync/now и
settings/save), темы dark/light.
