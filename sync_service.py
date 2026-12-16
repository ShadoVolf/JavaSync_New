"""Фоновый сервис веб-интерфейса JavaSync: клиент синхронизации + журнал.

По образцу TCH2200 (sync_service.py), где фоновый поток ведёт синхронизацию
SQLite -> MySQL. Здесь роль синхронизации выполняет Java-клиент
JavaSync2.jar, а сервис веб-интерфейса:

* managed  — запускает клиент `java -jar JavaSync2.jar` как дочерний процесс,
  читает его консоль (stdout+stderr), очищает ANSI-коды и разбирает события
  (запуск, циклы, отправка файлов, ошибки, ожидание прогонки);
* external — клиент запущен отдельно (как служба станции), сервис только
  проверяет его наличие и показывает состояние.

Все события пишутся в журнал SQLite (таблица events, файл auth_db_file из
settings.cfg) — аналог таблицы sync_log в TCH2200. Страница «Журнал» и
панель «Последние события» читают этот журнал.

Статус последнего цикла (время, статистика, ошибки) хранится для страницы
«Обзор» и JSON /api/status.
"""
from __future__ import annotations

import datetime
import logging
import os
import re
import signal
import subprocess
import threading
import time
from collections import deque
from typing import Optional

from config_loader import get_bool, get_int

logger = logging.getLogger(__name__)

ANSI_RE = re.compile(r"\x1b\[[0-9;?]*[A-Za-z]|\x1b\][^\x07]*\x07")

# ---------------------------------------------------------- разбор консоли
_RE_SYNC_ID = re.compile(r"Sync ID\s+(\S+)\s+Serial\s+(\S+)\s+IP\s+(\S+)")
_RE_CONNECTION = re.compile(r"Connection\.+\s+IP\s+(\S+)\s+PORT:\s*(\d+)")
_RE_FILE_SEND = re.compile(r"File\s+(\S+)\s+Send to Server", re.IGNORECASE)
_RE_FILE_OLD = re.compile(r"File\s+(\S+?)\s+deleted as old", re.IGNORECASE)
_RE_EXE_FINISH = re.compile(r"File\s+(\S+)\s+Send to Archive\s+.*Complete", re.IGNORECASE)


def clean_console_text(text: str) -> str:
    """Убирает ANSI-коды и обрабатывает backspace-«прогрессбар» консоли."""
    text = ANSI_RE.sub("", text)
    if "\b" in text:
        out: list[str] = []
        for ch in text:
            if ch == "\b":
                if out:
                    out.pop()
            else:
                out.append(ch)
        text = "".join(out)
    return text


class ConsoleParser:
    """Разбирает построчно консольный вывод Java-клиента в события.

    Уровни: INFO — штатная работа, WARNING — предупреждения
    (ожидание прогонки, пропущенное обновление), ERROR — ошибки
    отправки/соединения.
    """

    _ERROR_PATTERNS = (
        "Error send to Server", "Error send to archive", "error",
        "Exception", "SEVERE", "not in use!!!", "null response",
        "parse error", "Не удачная", "Не удается", "Ошибка",
    )
    _WARN_PATTERNS = (
        "Waiting for end temperature", "Update check skipped",
        "Program out of date", "Change active server",
        "Waiting for active server",
    )
    _SKIP_PREFIXES = ("[TIMING]",)

    def __init__(self, on_event):
        self.on_event = on_event      # callable(level, message)
        self._last_file: str | None = None
        self._cycle_files_sent = 0
        self._cycle_files_failed = 0
        self._cycle_files_old = 0
        self._cycle_active = False
        self._waiting_run = False

    def feed(self, raw_line: str) -> Optional[dict]:
        """Обработать строку консоли; вернуть распознанное событие или None."""
        line = clean_console_text(raw_line).rstrip()
        if not line.strip():
            return None
        if line.startswith(self._SKIP_PREFIXES):
            return None
        message = line.strip()

        # --- ключевые события ---
        m = _RE_SYNC_ID.search(message)
        if m:
            self.on_event("INFO",
                          f"Клиент запущен: ID {m.group(1)}, серийный {m.group(2)}, "
                          f"IP {m.group(3)}")
            return {"level": "INFO", "message": message, "kind": "start"}

        m = _RE_CONNECTION.search(message)
        if m:
            self.on_event("INFO",
                          f"Подключение к серверу приложений {m.group(1)}:{m.group(2)}")
            return {"level": "INFO", "message": message, "kind": "connection"}

        if "Synchronization started" in message:
            if "Search" in message:
                self._cycle_active = True
                self._cycle_files_sent = 0
                self._cycle_files_failed = 0
                self._cycle_files_old = 0
                return {"level": "INFO", "message": "Начат поиск локальных файлов",
                        "kind": "cycle_start"}
            if "WAIT" in message:
                sent, failed, old = (self._cycle_files_sent,
                                     self._cycle_files_failed,
                                     self._cycle_files_old)
                self._cycle_active = False
                self._waiting_run = False
                return {"level": "INFO", "kind": "cycle_end",
                        "message": f"Цикл завершён; отправлено {sent}, ошибок {failed}, "
                                   f"удалено как старые {old}"}
            return {"level": "INFO", "message": message, "kind": "cycle"}

        m = _RE_FILE_SEND.search(message)
        if m:
            self._last_file = m.group(1)
            if "Error send to Server" in message:
                self._cycle_files_failed += 1
                self.on_event("ERROR",
                              f"Ошибка записи на сервер: {self._last_file}")
                return {"level": "ERROR", "message": message, "kind": "file_error"}
            if "Error send to archive" in message:
                self._cycle_files_failed += 1
                self.on_event("WARNING",
                              f"Ошибка отправки в архив: {self._last_file}")
                return {"level": "WARNING", "message": message, "kind": "file_error"}
            if "Complete" in message and "Send to Server" in message:
                sent_archive = _RE_EXE_FINISH.search(message)
                self._cycle_files_sent += 1
                note = " (с отчётом)" if "ReportFile" in message else ""
                if sent_archive:
                    note += ", помещён в архив"
                self.on_event("INFO", f"Файл отправлен: {self._last_file}{note}")
                return {"level": "INFO", "message": message, "kind": "file_sent"}

        m = _RE_FILE_OLD.search(message)
        if m:
            self._cycle_files_old += 1
            self.on_event("INFO", f"Файл удалён как старый: {m.group(1)}")
            return {"level": "INFO", "message": message, "kind": "file_old"}

        if "Waiting for end temperature" in message:
            self._waiting_run = True
            return {"level": "WARNING", "message": "Ожидание завершения температурной прогонки",
                    "kind": "wait_run"}

        lowered = message.lower()
        # предупреждения проверяются первыми: строка вида
        # «Update check skipped: ConnectException» — это WARNING, а не ERROR
        if any(p.lower() in lowered for p in self._WARN_PATTERNS):
            self.on_event("WARNING", message[:300])
            return {"level": "WARNING", "message": message[:300], "kind": "warning"}
        if any(p.lower() in lowered for p in self._ERROR_PATTERNS):
            self.on_event("ERROR", message[:300])
            return {"level": "ERROR", "message": message[:300], "kind": "error"}

        # прочие содержательные строки — как INFO, без события в журнал
        return {"level": "INFO", "message": message, "kind": "raw"}

    @property
    def cycle_stats(self) -> dict:
        return {"sent": self._cycle_files_sent, "failed": self._cycle_files_failed,
                "old": self._cycle_files_old, "active": self._cycle_active,
                "waiting_run": self._waiting_run}


# ------------------------------------------------------------------- журнал
class EventStore:
    """Журнал событий веб-интерфейса и клиента (SQLite, таблица events)."""

    def __init__(self, db_path: str, keep_days: int = 90):
        self.db_path = db_path
        self.keep_days = max(1, keep_days)
        self._lock = threading.Lock()
        self._init_db()

    def _connect(self):
        import sqlite3
        conn = sqlite3.connect(self.db_path, timeout=5)
        conn.row_factory = sqlite3.Row
        return conn

    def _init_db(self) -> None:
        with self._lock:
            conn = self._connect()
            cursor = conn.cursor()
            cursor.execute("""
                CREATE TABLE IF NOT EXISTS events (
                    ID INTEGER PRIMARY KEY AUTOINCREMENT,
                    Date TEXT NOT NULL,
                    Level TEXT NOT NULL,
                    Source TEXT NOT NULL,
                    Message TEXT NOT NULL
                )
            """)
            cursor.execute(
                "CREATE INDEX IF NOT EXISTS idx_events_date ON events (Date)")
            cursor.execute(
                "CREATE INDEX IF NOT EXISTS idx_events_level ON events (Level)")
            # чистка старых записей
            cutoff = (datetime.datetime.now()
                      - datetime.timedelta(days=self.keep_days)
                      ).strftime("%Y-%m-%d %H:%M:%S")
            cursor.execute("DELETE FROM events WHERE Date < ?", (cutoff,))
            conn.commit()
            cursor.close()
            conn.close()

    def add(self, level: str, source: str, message: str) -> None:
        now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        message = (message or "").strip()[:2000]
        level = (level or "INFO").upper()
        try:
            with self._lock:
                conn = self._connect()
                cursor = conn.cursor()
                cursor.execute(
                    "INSERT INTO events (Date, Level, Source, Message) VALUES (?, ?, ?, ?)",
                    (now, level, source, message))
                conn.commit()
                cursor.close()
                conn.close()
        except Exception as e:  # noqa: BLE001
            logger.warning(f"Не удалось записать событие в журнал: {e}")

    def query(self, level: str = "", source: str = "", text: str = "",
              limit: int = 100, offset: int = 0) -> tuple[list[dict], int]:
        """Возвращает (страница событий, всего записей) по фильтрам."""
        where = ["1=1"]
        params: list = []
        if level:
            where.append("Level = ?")
            params.append(level.upper())
        if source:
            where.append("Source = ?")
            params.append(source)
        if text:
            where.append("Message LIKE ?")
            params.append(f"%{text}%")
        where_sql = " AND ".join(where)
        conn = self._connect()
        cursor = conn.cursor()
        cursor.execute(f"SELECT COUNT(*) FROM events WHERE {where_sql}", tuple(params))
        total = (cursor.fetchone() or [0])[0]
        cursor.execute(
            f"SELECT ID, Date, Level, Source, Message FROM events WHERE {where_sql} "
            f"ORDER BY ID DESC LIMIT ? OFFSET ?",
            tuple(params) + (limit, offset))
        rows = [dict(r) for r in cursor.fetchall()]
        cursor.close()
        conn.close()
        return rows, total

    def counts_today(self) -> dict:
        """Счётчики за сегодня: sent (файлы отправлены), errors, warnings."""
        day = datetime.datetime.now().strftime("%Y-%m-%d")
        conn = self._connect()
        cursor = conn.cursor()
        out = {}
        cursor.execute(
            "SELECT COUNT(*) FROM events WHERE Date >= ? AND Message LIKE 'Файл отправлен:%'",
            (day,))
        out["sent"] = cursor.fetchone()[0]
        cursor.execute("SELECT COUNT(*) FROM events WHERE Date >= ? AND Level = 'ERROR'", (day,))
        out["errors"] = cursor.fetchone()[0]
        cursor.execute("SELECT COUNT(*) FROM events WHERE Date >= ? AND Level = 'WARNING'", (day,))
        out["warnings"] = cursor.fetchone()[0]
        cursor.close()
        conn.close()
        return out

    def recent(self, limit: int = 12, source: str = "") -> list[dict]:
        rows, _ = self.query(source=source, limit=limit, offset=0)
        return rows


class EventsLoggingHandler(logging.Handler):
    """Пишет записи logging веб-приложения в журнал событий."""

    def __init__(self, store: EventStore, source: str = "web", level: int = logging.INFO):
        super().__init__(level=level)
        self._store = store
        self._source = source

    def emit(self, record: logging.LogRecord) -> None:
        try:
            message = record.getMessage()
            if record.levelno >= logging.ERROR:
                level = "ERROR"
            elif record.levelno >= logging.WARNING:
                level = "WARNING"
            else:
                level = "INFO"
            self._store.add(level, self._source, message)
        except Exception:  # noqa: BLE001
            self.handleError(record)


# -------------------------------------------------------------- воркер
class SyncWorker(threading.Thread):
    """Поток управления/мониторинга Java-клиента синхронизации."""

    def __init__(self, config: dict, settings_file: str = "settings.cfg"):
        super().__init__(name="sync-worker", daemon=True)
        self.config = config
        self.settings_file = settings_file
        self.mode = str(config.get("sync_mode", "managed")).strip().lower() or "managed"
        if self.mode not in ("managed", "external"):
            self.mode = "managed"
        self.java_path = str(config.get("java_path", "java")).strip() or "java"
        self.sync_jar = str(config.get("sync_jar", "JavaSync2.jar")).strip() or "JavaSync2.jar"
        self.stop_wait = get_int(config, "client_stop_wait", 10) or 10
        self.restart_delay = get_int(config, "client_restart_delay", 15) or 15
        self.auto_restart = get_bool(config, "client_auto_restart", True)
        self.console_log_file = str(config.get("console_log_file", "")).strip()

        self.store = EventStore(str(config.get("auth_db_file", "webapp.db")),
                                keep_days=get_int(config, "events_keep_days", 90))
        self.parser = ConsoleParser(self._client_event)

        self._stop_event = threading.Event()
        self._start_request = threading.Event()
        self._stop_request = threading.Event()

        self.status_lock = threading.Lock()
        self.started_at: str | None = None
        self.client_started_at: float | None = None   # monotonic
        self.client_alive = False
        self.client_exit_code: int | None = None
        self.last_start: str | None = None
        self.last_finish: str | None = None
        self.last_duration: float | None = None
        self.last_stats: dict = {}
        self.last_error: str | None = None
        self.scan_count = 0
        self.total_sent = 0
        self.total_failed = 0
        self.total_old = 0
        self.restart_count = 0
        self.waiting_run = False
        self.console_tail: deque[str] = deque(maxlen=200)
        self._proc: subprocess.Popen | None = None
        self._proc_lock = threading.Lock()
        self._log_fh = None

    # ------------------------------------------------------------- журнал
    def _client_event(self, level: str, message: str) -> None:
        self.store.add(level, "client", message)
        if level == "ERROR":
            with self.status_lock:
                self.last_error = message
        mail = None
        try:
            from mail_logger import get_mail_logger
            mail = get_mail_logger()
        except Exception:  # noqa: BLE001
            pass
        if mail is not None:
            if level == "ERROR":
                mail.error("Ошибка клиента синхронизации", message)
            elif level == "WARNING":
                mail.warning("Предупреждение клиента синхронизации", message)

    def log_event(self, level: str, message: str) -> None:
        self.store.add(level, "web", message)

    # ------------------------------------------------------------- процесс
    def _decode_console(self, data: bytes) -> str:
        enc = str(self.config.get("client_console_encoding", "auto")).strip().lower()
        candidates = {
            "auto": ["utf-8", "cp1251", "cp866"],
            "utf-8": ["utf-8"],
            "cp1251": ["cp1251"],
            "cp866": ["cp866"],
        }
        for enc_name in candidates.get(enc, ["utf-8", "cp1251", "cp866"]):
            try:
                return data.decode(enc_name)
            except (UnicodeDecodeError, LookupError):
                continue
        return data.decode("utf-8", errors="replace")

    def _console_reader(self, pipe, origin: str) -> None:
        """Читает поток консоли клиента построчно, кладёт события в журнал."""
        buffer = ""
        try:
            for chunk in iter(lambda: pipe.read(512), b""):
                buffer += self._decode_console(chunk)
                while "\n" in buffer or "\r" in buffer:
                    idx_n = buffer.find("\n")
                    idx_r = buffer.find("\r")
                    if idx_n == -1 or (idx_r != -1 and idx_r < idx_n):
                        idx = idx_r
                    else:
                        idx = idx_n
                    line, buffer = buffer[:idx], buffer[idx + 1:]
                    self._handle_console_line(line, origin)
        except (ValueError, OSError):
            pass  # поток закрыт при остановке клиента
        if buffer.strip():
            self._handle_console_line(buffer, origin)

    def _handle_console_line(self, line: str, origin: str) -> None:
        cleaned = clean_console_text(line).rstrip()
        if not cleaned.strip():
            return
        with self.status_lock:
            self.console_tail.append(cleaned[:500])
        if self._log_fh is not None:
            try:
                self._log_fh.write(
                    datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
                    + f" [{origin}] " + cleaned + "\n")
                self._log_fh.flush()
            except OSError:
                pass
        if origin == "stderr" and cleaned.startswith("["):
            # служебные сообщения ServletCom/Sync: сразу как ошибки
            self._client_event("ERROR", cleaned)
            return
        try:
            self.parser.feed(cleaned)
        except Exception as e:  # noqa: BLE001
            logger.debug(f"Ошибка разбора строки консоли: {e}")

    def _open_log_file(self) -> None:
        if not self.console_log_file:
            return
        try:
            if os.path.exists(self.console_log_file) \
                    and os.path.getsize(self.console_log_file) > 10 * 1024 * 1024:
                os.replace(self.console_log_file, self.console_log_file + ".1")
            self._log_fh = open(self.console_log_file, "a", encoding="utf-8",
                                errors="replace")
        except OSError as e:
            logger.warning(f"Не открыть файл консоли {self.console_log_file}: {e}")
            self._log_fh = None

    def _close_log_file(self) -> None:
        if self._log_fh is not None:
            try:
                self._log_fh.close()
            except OSError:
                pass
            self._log_fh = None

    def _spawn_client(self) -> bool:
        """Запускает java-клиент (managed)."""
        jar_path = self.sync_jar
        if not os.path.exists(jar_path):
            self.store.add("ERROR", "system",
                           f"Файл клиента не найден: {os.path.abspath(jar_path)}")
            return False
        cmd = [self.java_path, "-jar", jar_path]
        try:
            proc = subprocess.Popen(
                cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                stdin=subprocess.DEVNULL)
        except OSError as e:
            self.store.add("ERROR", "system",
                           f"Не удалось запустить клиент ({' '.join(cmd)}): {e}")
            return False
        with self.status_lock:
            self._proc = proc
            self.client_alive = True
            self.client_started_at = time.monotonic()
            self.client_exit_code = None
            self.last_start = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        self.store.add("INFO", "system", f"Клиент синхронизации запущен: {' '.join(cmd)}")
        t_out = threading.Thread(target=self._console_reader,
                                 args=(proc.stdout, "stdout"),
                                 name="client-stdout", daemon=True)
        t_err = threading.Thread(target=self._console_reader,
                                 args=(proc.stderr, "stderr"),
                                 name="client-stderr", daemon=True)
        t_out.start()
        t_err.start()
        return True

    def _shutdown_process(self, proc: subprocess.Popen) -> int:
        """Корректная остановка клиента: terminate -> kill по истечении stop_wait."""
        if proc.poll() is not None:
            return proc.returncode if proc.returncode is not None else 0
        try:
            if os.name == "nt":
                proc.terminate()
            else:
                proc.send_signal(signal.SIGTERM)
        except OSError:
            pass
        deadline = time.time() + self.stop_wait
        while time.time() < deadline:
            if proc.poll() is not None:
                return proc.returncode if proc.returncode is not None else 0
            time.sleep(0.2)
        try:
            proc.kill()
        except OSError:
            pass
        try:
            return proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            return -1

    def _cleanup_client(self, exit_code: int, reason: str) -> None:
        with self.status_lock:
            self._proc = None
            self.client_alive = False
            self.client_exit_code = exit_code
            self.last_finish = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            self.waiting_run = False
        if self.client_started_at:
            duration = time.monotonic() - self.client_started_at
            with self.status_lock:
                self.last_duration = duration
        self.store.add("INFO" if reason == "requested" else "WARNING",
                       "system", f"Клиент синхронизации остановлен ({reason}), "
                                 f"код выхода {exit_code}")
        mail = None
        try:
            from mail_logger import get_mail_logger
            mail = get_mail_logger()
        except Exception:  # noqa: BLE001
            pass
        if mail is not None and reason != "requested":
            mail.warning("Клиент синхронизации остановлен",
                         f"Причина: {reason}\nКод выхода: {exit_code}")

    # ------------------------------------------------------------- статус
    def trigger_start(self) -> bool:
        """Запросить запуск клиента (кнопка в веб-интерфейсе)."""
        if self.mode != "managed":
            return False
        if self.is_client_running():
            return False
        self._start_request.set()
        return True

    def trigger_stop(self) -> bool:
        """Запросить остановку клиента (кнопка в веб-интерфейсе)."""
        if self.mode != "managed":
            return False
        if not self.is_client_running():
            return False
        self._stop_request.set()
        return True

    def is_client_running(self) -> bool:
        """True если дочерний процесс клиента запущен."""
        with self.status_lock:
            proc = self._proc
        if proc is not None and proc.poll() is None:
            return True
        return False

    def status(self) -> dict:
        with self.status_lock:
            status = {
                "mode": self.mode,
                "alive": self.is_alive(),
                "client_alive": self.client_alive,
                "running_now": self.client_alive,
                "jar": self.sync_jar,
                "java": self.java_path,
                "started_at": self.started_at,
                "client_started_at": self.client_started_at,
                "client_uptime_sec": (round(time.monotonic() - self.client_started_at)
                                      if self.client_alive and self.client_started_at
                                      else None),
                "client_exit_code": self.client_exit_code,
                "last_start": self.last_start,
                "last_finish": self.last_finish,
                "last_duration_sec": round(self.last_duration, 1) if self.last_duration else None,
                "last_stats": dict(self.last_stats),
                "last_error": self.last_error,
                "scan_count": self.scan_count,
                "total_sent": self.total_sent,
                "total_failed": self.total_failed,
                "total_old": self.total_old,
                "restart_count": self.restart_count,
                "waiting_run": self.waiting_run,
            }
        if self.mode == "external":
            status["client_alive"] = self._detect_external_client()
            status["running_now"] = status["client_alive"]
        return status

    def console_lines(self, limit: int = 60) -> list[str]:
        with self.status_lock:
            lines = list(self.console_tail)
        return lines[-limit:]

    # ------------------------------------------------- external-мониторинг
    def _detect_external_client(self) -> bool:
        """Ищет запущенный java-процесс клиента (внешний запуск)."""
        try:
            if os.name == "nt":
                out = subprocess.run(
                    ["wmic", "process", "where", "name like '%java%'",
                     "get", "CommandLine"],
                    capture_output=True, text=True, timeout=10)
                return "JavaSync2" in (out.stdout or "")
            out = subprocess.run(["pgrep", "-af", "java"], capture_output=True,
                                 text=True, timeout=10)
            return "JavaSync2" in (out.stdout or "")
        except (OSError, subprocess.SubprocessError):
            return False

    def _external_cycle(self) -> None:
        alive = self._detect_external_client()
        with self.status_lock:
            was_alive = self.client_alive
            self.client_alive = alive
        if alive and not was_alive:
            self.store.add("INFO", "system", "Обнаружен запущенный клиент синхронизации "
                                             "(внешний запуск)")
            with self.status_lock:
                self.client_started_at = time.monotonic()
        elif not alive and was_alive:
            self.store.add("WARNING", "system",
                           "Клиент синхронизации не найден (внешний запуск)")

    # ---------------------------------------------------------------- циклы
    def _managed_loop(self) -> None:
        """Запуск/остановка клиента по запросам, автоперезапуск при падении."""
        first_start = True
        while not self._stop_event.is_set():
            if self._start_request.is_set():
                self._start_request.clear()
                if not self.is_client_running() and not self._stop_request.is_set():
                    self._spawn_client()
                    first_start = False
            if self._stop_request.is_set():
                self._stop_request.clear()
                with self.status_lock:
                    proc = self._proc
                if proc is not None and proc.poll() is None:
                    code = self._shutdown_process(proc)
                    self._cleanup_client(code, "запрошено из веб-интерфейса")
            # завершение процесса?
            with self.status_lock:
                proc = self._proc
            exited = proc is not None and proc.poll() is not None
            if exited:
                code = proc.returncode if proc.returncode is not None else -1
                reason = "завершён сам" if code == 0 else f"аварийный выход, код {code}"
                self._cleanup_client(code, reason)
                self.restart_count += 1
            # авто-старт: первый старт либо автоперезапуск после неожиданного выхода
            if (not self.is_client_running() and not self._stop_request.is_set()
                    and (first_start or (exited and self.auto_restart))):
                if not first_start:
                    self.store.add("INFO", "system",
                                   f"Автоперезапуск клиента через {self.restart_delay} с")
                    for _ in range(self.restart_delay):
                        if self._stop_event.is_set() or self._stop_request.is_set() \
                                or self._start_request.is_set():
                            break
                        time.sleep(1)
                    if self._stop_event.is_set() or self._stop_request.is_set():
                        continue
                self._spawn_client()
                first_start = False
            self._stop_event.wait(timeout=1.0)

    def _external_loop(self) -> None:
        while not self._stop_event.is_set():
            try:
                self._external_cycle()
            except Exception as e:  # noqa: BLE001
                logger.debug(f"Ошибка мониторинга внешнего клиента: {e}")
            self._stop_event.wait(timeout=10.0)

    # ------------------------------------------------------------------ run
    def run(self) -> None:
        self.started_at = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        self.store.add("INFO", "system",
                       f"Сервис веб-интерфейса запущен (режим {self.mode})")
        self._open_log_file()
        if self.mode == "managed":
            self._managed_loop()
        else:
            self._external_loop()
        # остановка: гасим клиент, если он под нашим управлением
        with self.status_lock:
            proc = self._proc
        if proc is not None and proc.poll() is None:
            code = self._shutdown_process(proc)
            self._cleanup_client(code, "остановка веб-интерфейса")
        self._close_log_file()
        self.store.add("INFO", "system", "Сервис веб-интерфейса остановлен")

    def stop(self) -> None:
        self._stop_event.set()
        self._start_request.set()   # будим поток для выхода


def build_worker(settings_file: str = "settings.cfg") -> SyncWorker:
    """Создать SyncWorker из settings.cfg."""
    from config_loader import read_or_create_settings
    config = read_or_create_settings(settings_file)
    return SyncWorker(config, settings_file)
