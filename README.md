# JavaSync — ветка `web2-simple-java6` (web-интерфейс v2, Java 1.6)

Клиент синхронизации файлов измерений (W2200 / KH2200 / KH7700) с web-интерфейсом
по образцу TCH2200. Реализация — только стандартная библиотека Java 1.6
(`com.sun.net.httpserver`), без внешних зависимостей. Ветка построена поверх
`web-simple-java6`; `javac.source/target=1.6` в NetBeans-проекте.

## Что нового относительно `web-simple-java6`

1. **Страница «Сервер»** — выбранный сервер синхронизации (IP:порт, время
   доступа, состояние), таблица всех серверов приложений (онлайн/офлайн,
   активный, AccessTime) и **лог подключения к серверу** (события уровня
   `SERVER`: получение списка серверов, выбор сервера).
2. **Ресурсы ПК и процесса** на Обзоре: CPU системы и процесса JavaSync2,
   ядра, load average, RAM системы, куча JVM, диски (каталог станции + все
   корни), ОС/Java/PID. IP текущего ПК — в состоянии синхронизации.
   Страница Обзора перезагружается каждые 10 с (Java 6, без fetch).
   Метрики Sun/Oracle читаются **рефлексией через public-интерфейс**
   `com.sun.management.OperatingSystemMXBean` — прямых ссылок на методы,
   отсутствующие в JDK 1.6 (`getSystemCpuLoad`/`getProcessCpuLoad` появились
   в JDK 7), в коде нет, поэтому проект собирается `javac -source 6 -target 6`.
   CPU процесса считается по дельте `getProcessCpuTime()` между двумя
   снимками, нормированной на число ядер. На не-Sun JVM эти поля — прочерк,
   остальное (куча, load average, диски, ОС, PID) работает везде.
3. **Страница «Настройки»** — все опции программы с редактированием для
   Администратора; **сохранение в MySQL на сервере Main** тем же протоколом,
   что обновление из `RegPaths.info`: POST `/settings/save` →
   `utyl.UpdateOptions` → сервлет `/Main/Programs` (Command=`UpdateOptions`,
   таблица `program_options_service`); после сохранения — `ForceLoadOptions`
   и перезапуск клиента для применения. Оператор ПСИ видит значения
   без правки (403 на сохранение).
4. **Тёмная/светлая тема**: CSS-переменные + `[data-theme]`, переключатель
   «◐ тема» в topbar, выбор в `localStorage` (IE9+; на старых IE — светлая).

## Страницы

| Страница | Содержимое |
|----------|-----------|
| Обзор | карточки, состояние синхронизации (выбранный сервер, IP ПК), ресурсы ПК и процесса, события |
| Сервер | выбранный сервер, таблица серверов, лог подключения |
| Файлы | 5 каталогов клиента, фильтр, пагинация |
| Настройки | все опции: редактирование (админ) / просмотр (оператор), сохранение в MySQL |
| Конфигурация | Sync.config + локальные опции + каталоги |
| Журнал | 500 событий |

Вход: `admin/admin` (Администратор), `operator/operator` (Оператор ПСИ),
HttpOnly-cookie 12 ч. JSON API: `/api/health`, `/api/status` (+monitor),
`/api/server`. Включение: `WebEnabled=1`, `WebPort=8080` в Sync.config.

## Сохранение настроек в MySQL

```
web /settings/save (POST opt_<Parametr>=<Value>)
  → utyl.UpdateOptions(ID, [{Parametr,Value}...])
  → сервлет /Main/Programs  Command="UpdateOptions"
  → MySQL program_options_service (update/insert по ID+Parametr)
```

Серверная часть уже есть в Main (ветка `fix_false_write_error`,
`servlets.programs.Servlet.Ajax.Programs`) — изменений на сервере не требуется.

## Состав кода

`src/web/`: `WebServer`, `WebRoutes`, `WebHandlers` (HTML), `WebSessions`,
`WebStatus`, `CSS` (темы light/dark), `WebMonitor` (ресурсы), `WebSettings`
(опции + MySQL + серверы), `WebSmokeTest`, `WebDevMain`.

Интеграция: `JavaSync2.main()` пишет лог подключения (SERVER-события),
заполняет STATUS и стартует `WebServer`; `SyncFiles` — хуки статистики.

## Smoke-тест

```bash
javac -source 6 -target 6 -encoding UTF-8 -cp "lib/*" -d build/classes \
    src/javasync2/*.java src/web/*.java
java -cp "build/classes:lib/*" web.WebSmokeTest
```

30 проверок: health/redirect/401, вход admin/operator, неверный пароль, все
страницы (включая Сервер/Настройки/Ресурсы), monitor в `/api/status`,
`/api/server`, 403 для оператора на `/settings/save`, темы dark/light.
