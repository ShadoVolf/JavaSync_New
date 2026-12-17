# JavaSync — ветка `web3-auth-java6` (web-интерфейс v3, Java 1.6)

Клиент синхронизации файлов измерений (W2200 / KH2200 / KH7700) с web-интерфейсом
по образцу TCH2200. Реализация — только стандартная библиотека Java 1.6
(`com.sun.net.httpserver`), без внешних зависимостей (для авторизации по БД
добавлен MySQL Connector/J 5.1.49 — Java 5+). Ветка построена поверх
`web2-simple-java6`; `javac.source/target=1.6` в NetBeans-проекте.

## Что нового относительно `web2-simple-java6`

1. **Авторизация по таблице «пользователи» MySQL** — как в RocketBot
   (`auth_service.py`), Java 6:
   - логин/пароль проверяются по таблице **«пользователи»** (если её нет —
     `users`); колонки подбираются автоматически (`login`/`логин`/`username`…,
     `password`/`пароль`…, `Role`/`роль`/`role_id`…);
   - **логин с пробелами вида «Прокофьев Д.В.»**: ввод нормализуется
     (неразрывные пробелы заменяются, лишние пробелы схлопываются), сначала
     точное совпадение, затем — сравнение без учёта пробелов и регистра:
     «Прокофьев Д.В.», «Прокофьев  Д. В.» и «ПРОКОФЬЕВ д.в.» дают одну
     учётную запись (в БД хранится любое из этих начертаний);
   - **роль «Администратор»** (справочник `users_roles_id`) — полный доступ;
     право **`JavaSync_Web`** в `users_roles_data` (Status=1) — Оператор ПСИ
     (только просмотр);
   - пароли: открытым текстом либо hex-хеш MD5/SHA-1/SHA-256 (32/40/64
     символа); пустой пароль вход не даёт; сравнение constant-time;
   - защита от перебора: не более **8 попыток входа в минуту с одного IP**;
   - фолбэк: если MySQL не настроен в Sync.config или недоступен — вход по
     локальным пользователям `admin/admin`, `operator/operator` (как в
     RocketBot без БД); страница входа показывает текущий режим;
   - **диагностика в журнале** (страница «Журнал», уровень SERVER): когда
     пользователь не найден — в журнале видно таблицу и список первых логинов
     из неё; когда найден, но пароль не подошёл — отдельная запись; если
     роль не заполнена — причина отказа на странице входа пишется явно.
   - JDBC-драйвер ищется в classpath и в `lib/MySQL/*.jar` рядом с программой.
2. **Перезапуск синхронизации с новыми настройками без перезапуска
   программы**: `SyncController` вынес из `JavaSync2.main()` управление
   Timer-циклами (SyncFiles, Runs_Sync, syncSetupFiles). Кнопка
   «Перезапустить синхронизацию» на странице «Настройки» (POST `/sync/restart`,
   только Администратор): остановка циклов → `ForceLoadOptions` (перечитывание
   опций с сервера, включая только что сохранённые) → запуск заново с новым
   интервалом `Time`, каталогами и фильтрами. Состояние циклов (работают /
   остановлены, число перезапусков) — на «Обзоре», «Настройках» и в
   `/api/status`.
3. **`/api/auth/me`** — JSON текущей сессии: пользователь, роль, режим
   авторизации (как в RocketBot).
4. Лог синхронизации: события циклов (`WebStatus.markCycleStart/End`),
   подключения к серверу (уровень `SERVER`), входы пользователей и
   перезапуски — всё в едином журнале (страница «Журнал», 500 событий).

## Настройка авторизации (Sync.config)

```
WebAuthEnabled:1            # 0 — отключить вход по БД (только локальные)
WebAuthHost:192.168.0.10    # сервер MySQL (обычно сервер Main)
WebAuthPort:3306
WebAuthDatabase:main        # имя БД с таблицей «пользователи»
WebAuthUser:root
WebAuthPassword:secret
WebAuthUsersTable:пользователи   # таблица пользователей (фолбэк: users)
WebAuthRolesTable:users_roles_id # справочник ролей
WebAuthRolesDataTable:users_roles_data  # права ролей
WebAuthAdminRole:Администратор    # имя роли с полным доступом
WebAuthFeature:JavaSync_Web       # имя права для Оператора ПСИ (Status=1)
```

Ключи добавляются в `Sync.config` вручную (`ConfigUtils.WriteConfig.AppendString`);
`ReadConfig.TestConfig` дополнительные ключи терпит — конфиг не пересоздаётся
(проверено тестом). Если `WebAuthHost`/`WebAuthDatabase`/`WebAuthUser` не
заданы — вход по локальным пользователям.

Требования к таблицам (как в RocketBot):

```
пользователи      (login/логин/username…, password/пароль…, Role/роль/role_id…)
users_roles_id    (id, name)                       — «Администратор»
users_roles_data  (Role/role_id…, name, Status)    — право JavaSync_Web, Status=1
```

## Страницы

| Страница | Содержимое |
|----------|------------|
| Вход | в заголовке и <title> — **серийный номер установки** («Установка № 76648» из `Serial#` в Sync.config) вместо названия программы |
| Обзор | карточка **«Серийный номер установки»**, в верхней панели — «установка № …», карточки, состояние синхронизации и циклов, режим входа, ресурсы ПК и процесса, события |
| Сервер | выбранный сервер, таблица серверов, лог подключения |
| Файлы | 5 каталогов клиента, фильтр, пагинация |
| Настройки | все опции: редактирование (админ) / просмотр (оператор), сохранение в MySQL, кнопка перезапуска синхронизации |
| Конфигурация | Sync.config + локальные опции + каталоги |
| Журнал | 500 событий |

Вход: по таблице «пользователи» (роль «Администратор» или право
`JavaSync_Web`) либо локальные `admin/admin`, `operator/operator`,
HttpOnly-cookie 12 ч. JSON API: `/api/health`, `/api/status` (+monitor,
+sync), `/api/server`, `/api/auth/me`. Включение web-сервера: `WebEnabled=1`,
`WebPort=8080` в Sync.config.

## Сохранение настроек в MySQL

```
web /settings/save (POST opt_<Parametr>=<Value>)
  → utyl.UpdateOptions(ID, [{Parametr,Value}...])
  → сервлет /Main/Programs  Command="UpdateOptions"
  → MySQL program_options_service (update/insert по ID+Parametr)
затем POST /sync/restart
  → SyncController.stop() → utyl.ForceLoadOptions(ID) → SyncController.start()
  → циклы синхронизации с новыми Time / каталогами / фильтрами
```

Серверная часть уже есть в Main (ветка `fix_false_write_error`,
`servlets.programs.Servlet.Ajax.Programs`) — изменений на сервере не требуется.

## Состав кода

`src/web/`: `WebServer`, `WebRoutes`, `WebHandlers` (HTML), `WebAuth`
(авторизация по таблице «пользователи»), `WebSessions`, `WebStatus`, `CSS`
(темы light/dark), `WebMonitor` (ресурсы), `WebSettings` (опции + MySQL +
серверы), `WebSmokeTest`, `WebAuthTest`, `WebDevMain`.
`src/javasync2/SyncController` — управление циклами синхронизации
(start/stop/restart), используется из `JavaSync2.main()` и web.

Интеграция: `JavaSync2.main()` пишет лог подключения (SERVER-события),
заполняет STATUS, запускает циклы через `SyncController` и стартует
`WebServer`; `SyncFiles` — хуки статистики.

## Smoke-тест

```bash
javac -source 6 -target 6 -encoding UTF-8 -cp "lib/*" -d build/classes \
    src/javasync2/*.java src/web/*.java
java -cp "build/classes:lib/*" web.WebSmokeTest
```

57 проверок: health/redirect/401, вход admin/operator, неверный пароль, все
страницы (включая Сервер/Настройки/Ресурсы), monitor в `/api/status`,
`/api/server`, `/api/auth/me`, 403 для оператора на `/settings/save` и
`/sync/restart`, перезапуск (302 + страница результата), ограничение перебора
(9-я попытка за минуту блокируется), темы dark/light, CSS без сессии и с правильным MIME text/css, имя пользователя в панели.

Юнит-тест WebAuth (`web.WebAuthTest`, запуск из каталога с `lib/MySQL`):
пароли plaintext/MD5/SHA-1/SHA-256, подбор колонок (латиница/кириллица),
лимит 8/мин, локальный фолбэк, загрузка JDBC-драйвера из `lib/MySQL`.
