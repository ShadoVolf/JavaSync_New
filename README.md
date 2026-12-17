# JavaSync — ветка `web-advanced-java17` (расширенный web-интерфейс, Java 17)

Клиент синхронизации файлов измерений (W2200 / KH2200 / KH7700) с расширенным
web-интерфейсом по образцу TCH2200. Реализация — стандартная библиотека Java 17
(`com.sun.net.httpserver` + современный язык: records, switch-выражения, text
blocks, var), без внешних зависимостей.

## Отличия от ветки `web-simple-java6`

| Возможность | web-simple-java6 | web-advanced-java17 |
|-------------|------------------|---------------------|
| Java | 1.6 | 17 |
| Пароли | открытый текст | SHA-256 hex-хеши |
| Роли | есть (admin/operator) | есть + запрет admin-действий (403) |
| «Синхронизировать сейчас» | — | кнопка на Обзоре (WebHooks) |
| Отметки файлов в журнале | — | каждый отправленный файл / ошибка |
| Экспорт CSV списка файлов | — | `/files/export.csv` с фильтром |
| Журнал: фильтры | — | уровень (INFO/ERROR) + текст + бейджи |
| Статус: автообновление | перезагрузка страницы 10 с | fetch `/api/status` 10 с |
| Обзор | базовый | + карточка uptime, последний файл, сводка каталога |

## Возможности web-интерфейса

* страницы: **Обзор** (5 карточек: очередь, отправлено, ошибки, циклы, uptime;
  состояние синхронизации с последним файлом; кнопка «Синхронизировать сейчас»
  для Администратора; последние события с бейджами уровней), **Файлы**
  (5 каталогов клиента, фильтр, пагинация, сводка каталога, экспорт CSV),
  **Конфигурация** (Sync.config, опции с сервера, каталоги), **Журнал**
  (до 500 событий, фильтры по уровню и тексту, бейджи INFO/ERROR);
* вход: `admin/admin` (Администратор), `operator/operator` (Оператор ПСИ);
  пароли сравниваются как SHA-256 hex-хеши (как TCH2200 допускает);
  сессия — HttpOnly-cookie `javasync_session` на 12 часов, SameSite=Lax;
* роли: Оператор ПСИ — только просмотр; admin-действия (`/sync/now`) дают 403;
* JSON API: `/api/health` (без авторизации), `/api/status` (сессия): статус
  + счётчики каталогов; Обзор обновляет его fetch() каждые 10 с;
* «Синхронизировать сейчас»: кнопка POST `/sync/now` -> `WebHooks.requestSyncNow()`
  -> ближайший тик `SyncFiles.run()` запускает цикл немедленно (флаг AtomicBoolean).
* адаптивный CSS (по образцу TCH2200), без внешних зависимостей.

## Включение

В `Sync.config`:

```ini
WebEnabled=1
WebPort=8080
```

## Маршруты

| Маршрут | Описание |
|---------|----------|
| `/login`, `/logout` | вход / выход |
| `/` | обзор (админ: кнопка «Синхронизировать сейчас») |
| `/files?dir=…&filter=…&offset=…` | файлы каталогов, пагинация |
| `/files/export.csv?dir=…&filter=…` | CSV списка файлов (`sep=;`) |
| `/config` | Sync.config + опции + каталоги |
| `/log?level=…&text=…` | журнал с фильтрами |
| `/api/status` | JSON статуса и счётчиков каталогов |
| `/api/health` | JSON health-check |
| `/sync/now` (POST) | внеочередной цикл (только Администратор) |

## Состав кода

Новый пакет `src/web/` (Java 17):

| Класс | Назначение |
|-------|-----------|
| `WebServer` | запуск/остановка HTTP-сервера (var, лямбда-роутер) |
| `WebRouter` | маршрутизация switch-выражением по path |
| `WebPages` | HTML-страницы на text blocks (records Dir/Row) |
| `WebSessions` | сессии; record User; пароли SHA-256 |
| `WebStatus` | живое состояние; record StatusEntry; журнал с фильтрами |
| `WebUtil` | esc/json/fmt утилиты |
| `Css` | CSS text block |
| `WebSmokeTest` | smoke-тест (25 проверок) |

Плюс `src/javasync2/WebHooks.java` — мост web → клиент
(`requestSyncNow`/`consumeSyncNow`, AtomicBoolean).

Интеграция: `JavaSync2.main()` заполняет `WebServer.STATUS`, вызывает
`WebServer.start()`; `SyncFiles`: markCycleStart/markCycleEnd/markFile,
досрочный цикл по consumeSyncNow; `utyl.getIPLocal()` — фикс NPE
в сетях без адресов 172.*/192.*.

## Smoke-тест

```bash
javac --release 17 -encoding UTF-8 -cp "lib/*" -d build/classes \
    src/javasync2/*.java src/web/*.java
java -cp "build/classes:lib/*" web.WebSmokeTest
```

Проверяет (25): health, редиректы, 401, 403 для Оператора, вход admin/operator,
неверный пароль, все страницы, CSV, фильтры журнала, `/api/status`,
`/sync/now` для обеих ролей, CSS.

## Сборка проекта

NetBeans-проект: в `nbproject/project.properties` установите
`javac.source=17`, `javac.target=17` (Java 17) — остальное без изменений.
