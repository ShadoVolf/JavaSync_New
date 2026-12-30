# Сборка и тестирование

## Требование совместимости

Клиент работает на станциях под Java 1.6 — все коммитимые классы
должны быть **class version 50**. Обычный `javac` из современных JDK
(8+) даёт class 52+ — коммитить его вывод НЕЛЬЗЯ.

## Сборка: ECJ 3.33, `-source 1.6 -target 1.6`

```sh
# 1) классы src -> build/classes (версия 50)
java -jar ecj-3.33.0.jar -source 1.6 -target 1.6 -encoding UTF-8 -nowarn \
    -cp "$(ls lib/*.jar | tr '\n' ':')" -d build/classes $(find src -name "*.java")

# 2) тесты -> build/test-classes (тот же ECJ)
java -jar ecj-3.33.0.jar -source 1.6 -target 1.6 -encoding UTF-8 -nowarn \
    -cp "build/classes:$(ls lib/*.jar | tr '\n' ':')" \
    -d build/test-classes $(find test -name "*.java")

# проверка версии классов
python3 - <<'EOF'
import struct, glob
bad = [f for f in glob.glob('build/**/*.class', recursive=True)
       if struct.unpack('>H', open(f,'rb').read(8)[6:8])[0] != 50]
print('не class 50:', bad if bad else 'нет — все 50')
EOF
```

### dist/JavaSync2.jar

Jar пересобирается заменой классов пакета `javasync2/`, `web/`,
`Options/`, `Servers/` из `build/classes` при сохранении манифеста,
порядка записей и добавлении новых классов (скрипт
`scripts/w5250_rebuild_jar.py` — вне репозитория). Проверка после
сборки: манифест байт-в-байт с прежним, состав классов совпадает, все
class 50, запуск `JarStandaloneSmokeTest` (jar должен работать БЕЗ
lib/ConnectUtils.jar — функциональность ConnectUtils встроена).

### Ловушка .gitignore

`.gitignore` содержит `*.class` — собранные классы `build/classes`
отслеживаются в git, поэтому новые классы добавляются с `git add -f`
(иначе они просто не попадут в коммит, а сборка на другой машине
потеряет файл).

## Самопроверки

Запуск из корня репозитория (контрольные кадры — `test/data/`):

```sh
CP="build/test-classes:build/classes:$(echo lib/*.jar | tr ' ' ':')"

# --- распознавание экранов ---
java -cp "$CP" javasync2.W2200OcrSelfTest        # 13 кадров W2200
java -cp "$CP" javasync2.KH7700OcrSelfTest       # ACTIVE/PASSIVE/Process end
java -cp "$CP" javasync2.TTSSelfTest             # камеры + титул + негативы
java -cp "$CP" javasync2.W5250SelfTest           # Ready/Measuring/Plating + негативы
java -cp "$CP" javasync2.KH2200SelfTest          # кадр работы + камера одна + негативы

# --- троттлинг уведомлений ---
java -cp "$CP" javasync2.TTSChatThrottleSelfTest
java -cp build/test-classes:build/classes javasync2.DeviationThrottleSelfTest

# --- файлы и настройки ---
java -cp "$CP" javasync2.OptionsBackslashSelfTest
java -cp "$CP" javasync2.SetupTypeSelfTest
java -cp "$CP" javasync2.SetupFilesRestoreSelfTest
java -cp "$CP" web.WebSetupFilesSelfTest
java -cp "$CP" javasync2.GetIdEmptyResponseTest
java -cp "$CP" javasync2.RegLocalOptionsPriorityTest
java -cp "$CP" javasync2.SetupWebDeferredSelfTest

# --- сеть и web ---
java -Dappserver.readTimeout=3000 -Dappserver.connectTimeout=2000 \
     -cp "$CP" BlackHoleTimeoutTest        # package по умолчанию!
java -cp "$CP" web.ServerSelectTest
java -cp "$CP" web.WebAuthTest
java -cp "$CP" web.WebSmokeTest             # ~185 проверок страниц и API

# --- jar отдельным процессом ---
mkdir -p build/jar-test/dist && cp dist/JavaSync2.jar build/jar-test/dist/ \
    && cp -r dist/lib build/jar-test/dist/
java -cp "build/test-classes:build/classes:lib/*" \
     javasync2.JarStandaloneSmokeTest build/jar-test
```

Примечания:

- `W2200PrepareAwtTest` требует X11-дисплей — на headless-стенде не
  выполняется.
- `JarStandaloneSmokeTest` запускать С аргументом-каталогом
  (`build/jar-test`): без аргумента он использует текущий каталог и
  затирает рабочий `Sync.config`/`RegSettings.json`.
- `WebSmokeTest` содержит окружение-зависимую проверку «files page run
  dir tab» — периодически флаки (зафиксирована как до-существующая);
  при анализе падения сверять с чистым HEAD.

## Тестовые данные

`test/data/` — реальные скриншоты станций (декабрь 2026) и синтетические
контрольные кадры (TTS100_title_only.png — титул без панелей;
W5250 «Plating…» — глифы дорисованы в статус-бар стоп-кадра).
Отрицательные проверки прогоняют кадры «чужих» установок через все
анализаторы — ложных срабатываний быть не должно.
