# Конфигурация и опции

## Sync.config (локальный файл, корень программы)

| Ключ | Назначение |
|---|---|
| `Equipment` | тип оборудования (W2200) |
| `Serial#` | серийный номер установки — обязателен, без него программа не стартует |
| `Application_Server_Main` + `..._Port` | основной сервер приложений (имя или IP) |
| `Application_Server_Reserv` + `..._Port` | резервный сервер |
| `WebEnabled` | `1` — поднять встроенный web-интерфейс |
| `WebPort` | порт web-интерфейса (по умолчанию 8080) |
| `WebAuthEnabled` | `1` — проверять логин/пароль через сервер приложений (фолбэк — локальная пара) |
| `WebLocalLogin` / `WebLocalPassword` | локальная пара для входа в web (фолбэк, admin/admin) |
| `WebLogVerbose` | `1` — полный журнал (подробные строки циклов) |

Пример:

```ini
Equipment:W2200
Serial#:76648
Application_Server_Main:MES1
Application_Server_Main_Port:8080
Application_Server_Reserv:D-0215
Application_Server_Reserv_Port:8080
WebAuthEnabled:1
WebLocalLogin:admin
WebLocalPassword:admin
WebLogVerbose:1
```

## Серверные опции (таблица program_options, загружаются при старте)

### Включение и периоды циклов

| Опция | Значение по умолчанию | Назначение |
|---|---|---|
| `Time` | 20 (при ошибке разбора), минимум 1 | базовый интервал, сек: SyncFiles — Time, Runs — Time×10, набор — Time×5 |
| `RunsFilesSyncronization` | 0 | `1` — цикл Run-файлов |
| `SetupFilesSyncronization` | 0 | `1` — цикл файлов набора установки |
| `ScreenShotSyncronization` | 0 | `1` — цикл скриншотов |
| `ScreenShotIntervalMin` | 5 | период цикла скриншотов, мин (минимум 1) |

### Файлы и фильтры

| Опция | Назначение |
|---|---|
| `Filtr` | маска файлов измерений (`.+\.mdb`, `.+\.qcc`) |
| `SetupFiltr` | маска файлов набора установки |
| `ServerFileDirectory` | ИМЯ папки набора на сервере (не локальный путь) |

### Каталоги

Создаются автоматически при отсутствии (`utyl.ensureOptionDirectories` —
при старте и каждом запуске циклов; смена шаблонных путей не оставляет
циклы без каталогов):

| Опция | Назначение |
|---|---|
| `SetupFileDirectory` | настройки/профили (корень набора) |
| `RunFileDirectory` | очередь измерений |
| `ArchiveLocalDirectory` | локальный архив |
| `CalibratonDirectory` | калибровки |
| `RunFile` | Run-файлы (Current1.mdb / Current2.mdb / TTSProduction.mdb) |
| `MeasureFilesDirectory` | обработанные замеры (Excel) |
| `OriginalFilesDirectory` | оригиналы файлов |
| `OptionsFileDirectory` | файлы опций |

### Контроль температуры W2200

| Опция | По умолчанию | Назначение |
|---|---|---|
| `W2200TempDT` | 30 (= 3.0 °C) | допуск dt в ДЕСЯТЫХ градуса |
| `W2200WarnTimeMin` | 10 | сколько минут держится \|Set−Actual\| > dt до WARNING |
| `W2200ErrorTimeMin` | 30 | … до ERROR (далее троттлинг: раз в 10 мин, максимум 5) |

### Системные свойства JVM

| Свойство | Назначение |
|---|---|
| `appserver.connectTimeout` / `appserver.readTimeout` | таймауты обмена с сервером |
| `javasync.setup.webwait.ms` | дедлайн отложенного старта цикла набора (60 000 мс) |

## Setup_M_Type — тип настроек

Код НАБОРА файлов установки (запрашивается у сервера по карте машины).
Saunders со старым типом настроек ведётся в отдельном наборе 27 при
M_Type=1; реальный тип машины (M_ID) используется для особых масок «8»
и калибровок. Отображается в консоли при старте (`utyl.printSetupType`)
и на странице «Обзор» (бейдж «цикл ждёт загрузки web» на время
отложенного старта).

## Приоритеты настроек и регистрация

- `getProgramID` по Serial+IP; пустой ответ/новый IP → `RegProgramID`:
  программа регистрируется, и её ЛОКАЛЬНЫЕ настройки записываются в БД
  ВМЕСТО шаблона (приоритет локальной машины — RegLocalOptionsPriorityTest).
- `RegSettings.json` — локальный кэш (ID + опции) на случай
  недоступности сервера; пустой ответ сервера не считается ID.
- Изменение опций через web («Настройки» → `UpdateOptions`) → запись в
  БД с удвоением «\» → `SyncController.restart()` — циклы перезапускаются
  с новыми интервалами и каталогами без перезапуска программы.
