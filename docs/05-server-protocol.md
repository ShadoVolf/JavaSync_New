# Обмен с сервером приложений

## Транспорт

`ServletCom` (`Servers.Apps.Send`) — HTTP POST на `http://<server>:<port>/<Servlet>`,
тело — **Java-сериализация** (`ObjectOutputStream`): запрос `HashMap`
(или `Vector`), ответ — `HashMap` / `Vector` / `String`
(`Content-Type: application/x-java-serialized-object`). Сервер —
приложение Main (Tomcat), ветки репозитория сервера не входят в этот
клиент.

Таймауты соединения и чтения — свойства `appserver.connectTimeout` /
`appserver.readTimeout` (см. BlackHoleTimeoutTest): «зависший» сервер
не вешает клиент.

Активный сервер: `Application_Server_Main` / `Application_Server_Reserv`
(+ порты) из `Sync.config`, проверка `TestServer`, `ListServers` по IP;
после выбора кэшируется (троттлинг перепроверки 60 с).

## Сервлеты

### Регистрация и опции

| Сервлет | Направление | Назначение |
|---|---|---|
| `getProgramID` | запрос | ID программы по Serial+IP («» — не зарегистрирована) |
| `RegProgramID` | запрос | регистрация новой программы, ответ «900» — ID |
| `Programs` (`UpdateOptions`) | запрос | запись опций в program_options (при регистрации и из web-настроек) |
| `Log_Servlet` | запрос | запись строки в журнал сервера |
| `ErrorLog_Servlet` | запрос | сообщение в ящик warning/error → **письмо/чат** (MailBoxes классифицирует по тексту) |

Результат регистрации — `RegSettings.json` (ID, Serial, IP, Date,
Options) — локальный кэш, читается при недоступности сервера. При
регистрации по новому IP локальные настройки записываются в БД вместо
шаблона (RegLocalOptionsPriorityTest).

Символ «\» в значениях опций удваивается перед отправкой (`utyl.
doubleBackslashesInValues`) — сервер подставляет значения в SQL
строчным литералом, и MySQL «съедает» один уровень; симметрично.

### Файлы

| Сервлет | Назначение |
|---|---|
| `WriteFile` / `GetWriteFilesData` | выгрузка файлов измерений, список уже известных серверу |
| `UploadRunFile` | Run-файлы (Current*.mdb, TTSProduction.mdb) |
| `Get_Setup_Files_Table` | таблица файлов набора установки |
| `Send_Setup_File` | выгрузка файла в набор |
| `Sync_Setup_Files_Servlet` | перенос staging в основную таблицу |
| `Write_Setup_Files_Servlet` / `TestSetupFilesServlet` | запись/проверка набора |
| `GetCalFilesNames` / `Upload_Call_Files_Servlet` | калибровки |
| `UploadScreenShot` | статус установки + аннотированный скриншот (PNG) |

## Формат UploadScreenShot

Общие ключи: `ID`, `IP`, `Serial`, `Type=Sync`, `DateTime`,
`ScreenW/ScreenH`, `Chambers` (Vector из HashMap-строк камер),
`HasWarning`/`HasError` (0/1), `Device`.

Для скриншота те же ключи + `FileName`, `ScreenShot` (byte[] PNG).

Строка камеры W2200: `Camera`, `Status=RUN|STOP`, `Set`/`Actual` (текст),
`SetTemp`/`ActualTemp` (числа), `Alarm=OK|WARNING|ERROR`, `DateTime`.

Device-специфичные ключи (дополнительно к строкам камер):

| Тип | Ключи |
|---|---|
| `Device=KH7700` | `State=ACTIVE\|PASSIVE`, `DataFile`, `Message` («Process end» при замер завершён); строка камеры одна, температура в Actual/ActualTemp |
| `Device=TTS100` | `State=RUN\|IDLE\|ERROR\|UNKNOWN\|NOT_VISIBLE`, `Message`; Status=RUN для RUN/ERROR, STOP для IDLE/UNKNOWN/NOT_VISIBLE; Alarm=OK или «ERROR: …» |
| `Device=W5250` | `State=RUN\|STOP\|UNKNOWN`, `Mode=MEASURE\|PLATING\|OTHER`, `Message`; строка камеры одна, Set/Actual пустые (параметры не снимаются) |

Серверная сторона (MySQL): program_options (опции, таблица
program_options_service), ящики MailBoxes для ErrorLog. Изменения
сервера для новых ключей Device не требуются — клиент шлёт совместимый
с W2200 формат.
