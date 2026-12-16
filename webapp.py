"""Веб-интерфейс JavaSync на FastAPI.

По образцу TCH2200 (webapp.py). Возможности:

* вход по локальной таблице пользователей SQLite с ролями «Администратор»
  и «Оператор ПСИ» (по образцу RoketBot/TCH2200, модуль auth.py);
* страницы: Обзор (состояние клиента синхронизации, очередь файлов,
  последние события), Файлы (каталоги очереди/архива с фильтрами и
  экспортом CSV), Конфигурация (Sync.config + опции клиента), Журнал
  (события клиента и веб-интерфейса);
* роли: Администратор — полный доступ и кнопки «Запустить»/«Остановить»
  клиент, Оператор ПСИ — просмотр;
* работа в общей сети: сервер слушает web_host (по умолчанию 0.0.0.0),
  в консоль выводятся адреса LAN;
* управление Java-клиентом JavaSync2.jar в том же процессе (managed) или
  мониторинг внешне запущенного клиента (external) — можно запустить
  веб-интерфейс как единственную службу станции:
      python webapp.py
  Консольный запуск клиента (java -jar JavaSync2.jar) остаётся как раньше
  (режим external: sync_mode=external в settings.cfg).

Запуск:  pip install -r requirements.txt && python webapp.py
"""
from __future__ import annotations

import csv
import io
import logging
import os
import time
from datetime import datetime

from fastapi import FastAPI, Form, HTTPException, Request
from fastapi.responses import (HTMLResponse, JSONResponse, PlainTextResponse,
                               RedirectResponse, StreamingResponse)
from fastapi.staticfiles import StaticFiles
from fastapi.templating import Jinja2Templates

import auth
from config_loader import (get_bool, get_int, get_local_ip, read_or_create_settings,
                           read_reg_settings, read_sync_config, check_server,
                           get_client_options, get_client_meta)
from mail_logger import MailLoggingHandler, get_mail_logger, init_mail_logger
from sync_service import SyncWorker, build_worker

logger = logging.getLogger(__name__)

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
TEMPLATES = Jinja2Templates(directory=os.path.join(BASE_DIR, "templates"))

APP_CONFIG: dict = {}
_worker: SyncWorker | None = None

# Каталоги клиента для страницы «Файлы»: ключ опции -> подпись
DIR_LABELS = [
    ("RunFileDirectory", "Очередь измерений (RunFileDirectory)"),
    ("ArchiveLocalDirectory", "Локальный архив (ArchiveLocalDirectory)"),
    ("MeasureFilesDirectory", "Обработанные замеры (MeasureFilesDirectory)"),
    ("OriginalFilesDirectory", "Оригиналы файлов (OriginalFilesDirectory)"),
    ("SetupFileDirectory", "Настройки/профили (SetupFileDirectory)"),
]
LEVELS = ("INFO", "WARNING", "ERROR")
SOURCES = ("client", "web", "system")

PUBLIC_PATHS = ("/login", "/static", "/api/health")
_SERVER_CACHE: dict = {"ts": 0.0, "data": []}


# ------------------------------------------------------------- каталоги
def _resolve_path(path: str) -> str:
    """Абсолютный путь каталога; относительный — от рабочего каталога станции."""
    if not path:
        return ""
    return path if os.path.isabs(path) else os.path.join(os.getcwd(), path)


def dir_listing(path: str, name_filter: str = "", limit: int = 50,
                offset: int = 0) -> tuple[list[dict], int, bool]:
    """Список файлов каталога: (страница, всего, каталог существует)."""
    full = _resolve_path(path)
    if not path or not os.path.isdir(full):
        return [], 0, False
    entries: list[dict] = []
    try:
        for name in os.listdir(full):
            fp = os.path.join(full, name)
            if not os.path.isfile(fp):
                continue
            if name_filter and name_filter.lower() not in name.lower():
                continue
            try:
                st = os.stat(fp)
                entries.append({"name": name, "size": st.st_size,
                                "mtime": datetime.fromtimestamp(st.st_mtime)
                                .strftime("%Y-%m-%d %H:%M:%S")})
            except OSError:
                continue
    except OSError:
        return [], 0, False
    entries.sort(key=lambda e: e["mtime"], reverse=True)
    total = len(entries)
    return entries[offset:offset + limit], total, True


def dir_summary(path: str) -> dict:
    """Сводка каталога: существует, количество файлов, общий размер."""
    full = _resolve_path(path)
    if not path or not os.path.isdir(full):
        return {"exists": False, "path": path, "count": 0, "size": 0}
    count, size = 0, 0
    try:
        for name in os.listdir(full):
            fp = os.path.join(full, name)
            if os.path.isfile(fp):
                count += 1
                try:
                    size += os.path.getsize(fp)
                except OSError:
                    pass
    except OSError:
        pass
    return {"exists": True, "path": path, "count": count, "size": size}


def dirs_info() -> list[dict]:
    """Сводка по всем каталогам клиента из опций RegSettings.json."""
    options = get_client_options(APP_CONFIG)
    result = []
    for key, label in DIR_LABELS:
        path = options.get(key, "")
        summary = dir_summary(path)
        summary.update({"key": key, "label": label})
        result.append(summary)
    return result


def servers_info() -> list[dict]:
    """Серверы приложений из Sync.config + TCP-проверка (кэш 30 с)."""
    now = time.monotonic()
    if now - _SERVER_CACHE["ts"] < 30 and _SERVER_CACHE["data"]:
        return _SERVER_CACHE["data"]
    cfg = read_sync_config(str(APP_CONFIG.get("sync_config_file", "Sync.config")))
    servers = [
        {"role": "Основной", "ip": cfg.get("Application_Server_Main", ""),
         "port": cfg.get("Application_Server_Main_Port", "")},
        {"role": "Резервный", "ip": cfg.get("Application_Server_Reserv", ""),
         "port": cfg.get("Application_Server_Reserv_Port", "")},
    ]
    for srv in servers:
        try:
            port = int(srv["port"] or 0)
        except ValueError:
            port = 0
        available = check_server(srv["ip"], port, timeout=1.5)
        srv["available"] = "" if available is None else ("да" if available else "нет")
    _SERVER_CACHE["ts"] = now
    _SERVER_CACHE["data"] = servers
    return servers


# --------------------------------------------------------------------- app
def create_app(config: dict) -> FastAPI:
    global APP_CONFIG
    APP_CONFIG = config
    app = FastAPI(title="JavaSync", docs_url=None, redoc_url=None, openapi_url=None)
    app.mount("/static", StaticFiles(directory=os.path.join(BASE_DIR, "static")),
              name="static")

    @app.middleware("http")
    async def auth_middleware(request: Request, call_next):
        path = request.url.path
        public = any(path == p or path.startswith(p + "/") for p in PUBLIC_PATHS)
        if not public:
            session = auth.get_session(request.cookies.get(auth.SESSION_COOKIE))
            request.state.session = session
            if session is None:
                if path.startswith("/api/"):
                    return JSONResponse({"error": "Не авторизован"}, status_code=401)
                return RedirectResponse(f"/login?next={path}", status_code=302)
        return await call_next(request)

    def base_ctx(request: Request, **extra) -> dict:
        session = getattr(request.state, "session", None) or {}
        ctx = {
            "request": request,
            "username": session.get("username"),
            "role": session.get("role"),
            "is_admin": bool(session.get("is_admin")),
            "page": "",
            "error": None,
        }
        ctx.update(extra)
        return ctx

    def require_admin(request: Request) -> dict:
        session = getattr(request.state, "session", None)
        if not session or not session.get("is_admin"):
            raise HTTPException(status_code=403,
                                detail="Доступно только Администратору")
        return session

    def worker() -> SyncWorker | None:
        return get_worker()

    # ------------------------------------------------------------- вход/выход
    @app.get("/login", response_class=HTMLResponse)
    async def login_page(request: Request, next: str = "/", error: str | None = None):
        if auth.get_session(request.cookies.get(auth.SESSION_COOKIE)):
            return RedirectResponse("/", status_code=302)
        return TEMPLATES.TemplateResponse(request, "login.html",
                                          {"request": request, "next": next,
                                           "error": error})

    @app.post("/login")
    async def login(request: Request, username: str = Form(default=""),
                    password: str = Form(default=""), next: str = Form(default="/")):
        ip = request.client.host if request.client else "unknown"
        if not auth.login_allowed(ip):
            return RedirectResponse(
                "/login?error=Слишком+много+попыток+входа+—+подождите+минуту",
                status_code=302)
        result = auth.authenticate(APP_CONFIG, username, password)
        mail = get_mail_logger()
        if not result.get("ok"):
            logger.warning(f"Неудачная попытка входа ({ip}): {result.get('error')}")
            if mail is not None:
                mail.warning("Неудачная попытка входа",
                             f"IP: {ip}\nЛогин: {username[:64]}\n"
                             f"Причина: {result.get('error')}")
            from urllib.parse import quote
            return RedirectResponse(
                f"/login?error={quote(result.get('error', 'Ошибка входа'))}",
                status_code=302)
        token = auth.create_session(APP_CONFIG, result["username"],
                                    result["role"], result["is_admin"])
        logger.info(f"Вход: {result['username']} (роль: {result['role']}, IP: {ip})")
        if mail is not None:
            mail.info("Вход в веб-интерфейс",
                      f"Пользователь: {result['username']}\n"
                      f"Роль: {result['role']}\nIP: {ip}")
        safe_next = next if next.startswith("/") and not next.startswith("//") else "/"
        response = RedirectResponse(safe_next, status_code=302)
        response.set_cookie(auth.SESSION_COOKIE, token,
                            max_age=auth.session_ttl_seconds(APP_CONFIG),
                            httponly=True, samesite="lax", path="/")
        return response

    @app.get("/logout")
    async def logout(request: Request):
        auth.drop_session(request.cookies.get(auth.SESSION_COOKIE))
        response = RedirectResponse("/login", status_code=302)
        response.delete_cookie(auth.SESSION_COOKIE, path="/")
        return response

    @app.get("/api/health")
    async def health():
        return {"ok": True, "service": "JavaSync web"}

    # ---------------------------------------------------------------- обзор
    @app.get("/", response_class=HTMLResponse)
    async def dashboard(request: Request):
        ctx = base_ctx(request, page="dashboard")
        w = worker()
        mail = get_mail_logger()
        store = w.store if w else None
        ctx["worker"] = w.status() if w else {"alive": False, "client_alive": False}
        ctx["mail"] = mail.stats() if mail else {"enabled": False}
        ctx["meta"] = get_client_meta(APP_CONFIG)
        ctx["sync_config"] = read_sync_config(
            str(APP_CONFIG.get("sync_config_file", "Sync.config")))
        ctx["dirs"] = dirs_info()
        ctx["servers"] = servers_info()
        if store is not None:
            ctx["counts_today"] = store.counts_today()
            ctx["recent_log"] = store.recent(limit=12)
        else:
            ctx["counts_today"] = {"sent": 0, "errors": 0, "warnings": 0}
            ctx["recent_log"] = []
        ctx["console"] = w.console_lines(limit=30) if w else []
        return TEMPLATES.TemplateResponse(request, "dashboard.html", ctx)

    @app.get("/api/status")
    async def api_status():
        w = worker()
        mail = get_mail_logger()
        return {"worker": w.status() if w else {"alive": False, "client_alive": False},
                "mail": mail.stats() if mail else {"enabled": False},
                "sessions": auth.active_sessions(),
                "dirs": dirs_info(),
                "servers": servers_info(),
                "console": w.console_lines(limit=30) if w else []}

    # ---------------------------------------------------------------- файлы
    def _dir_options() -> list[tuple[str, str]]:
        options = get_client_options(APP_CONFIG)
        result = []
        for key, label in DIR_LABELS:
            if options.get(key):
                result.append((key, label))
        return result

    def _dir_path(key: str) -> str:
        options = get_client_options(APP_CONFIG)
        return options.get(key, "")

    @app.get("/files", response_class=HTMLResponse)
    async def files_page(request: Request, dir: str = "", name: str = "",
                         page: int = 1, per_page: int = 50):
        ctx = base_ctx(request, page="files")
        page = max(1, page)
        per_page = min(max(10, per_page), 200)
        dir_key = dir if dir else (_dir_options()[0][0] if _dir_options() else "")
        path = _dir_path(dir_key)
        rows, total, exists = dir_listing(path, name or "", per_page,
                                          (page - 1) * per_page)
        ctx.update({"rows": rows, "dir_exists": exists, "dir_path": path,
                    "dir_key": dir_key, "dir_options": _dir_options(),
                    "f_name": name, "total": total, "page": page,
                    "per_page": per_page,
                    "pages": max(1, (total + per_page - 1) // per_page)})
        return TEMPLATES.TemplateResponse(request, "files.html", ctx)

    @app.get("/files/export.csv")
    async def files_export(dir: str = "", name: str = ""):
        dir_key = dir if dir else (_dir_options()[0][0] if _dir_options() else "")
        path = _dir_path(dir_key)
        try:
            rows, total, exists = dir_listing(path, name or "", 100000, 0)
        except Exception as e:  # noqa: BLE001
            return PlainTextResponse(f"Ошибка: {e}", status_code=503)
        buf = io.StringIO()
        writer = csv.writer(buf, delimiter=";")
        writer.writerow(["Каталог", "Имя файла", "Размер, байт", "Изменён"])
        for r in rows:
            writer.writerow([path, r["name"], r["size"], r["mtime"]])
        out = io.BytesIO(buf.getvalue().encode("utf-8-sig"))
        return StreamingResponse(out, media_type="text/csv",
                                 headers={"Content-Disposition":
                                          "attachment; filename=javasync_files.csv"})

    # ---------------------------------------------------------- конфигурация
    @app.get("/config", response_class=HTMLResponse)
    async def config_page(request: Request):
        ctx = base_ctx(request, page="config")
        ctx["sync_config"] = read_sync_config(
            str(APP_CONFIG.get("sync_config_file", "Sync.config")))
        ctx["sync_config_exists"] = bool(ctx["sync_config"])
        options = get_client_options(APP_CONFIG)
        dirs = []
        for key, label in DIR_LABELS:
            path = options.pop(key, "") if key in options else ""
            summary = dir_summary(path)
            dirs.append({"key": key, "label": label, "path": path,
                         "exists": summary["exists"], "count": summary["count"]})
        ctx["dirs"] = dirs
        ctx["options"] = options
        ctx["meta"] = get_client_meta(APP_CONFIG)
        return TEMPLATES.TemplateResponse(request, "config.html", ctx)

    # ---------------------------------------------------------------- журнал
    @app.get("/log", response_class=HTMLResponse)
    async def log_page(request: Request, level: str = "", source: str = "",
                       q: str = "", page: int = 1):
        ctx = base_ctx(request, page="log")
        page = max(1, page)
        per_page = 100
        w = worker()
        if w is None:
            ctx["rows"], ctx["total"] = [], 0
        else:
            rows, total = w.store.query(level=level, source=source, text=q or "",
                                        limit=per_page, offset=(page - 1) * per_page)
            ctx["rows"], ctx["total"] = rows, total
        ctx.update({"levels": LEVELS, "sources": SOURCES,
                    "f_level": level, "f_source": source, "f_q": q,
                    "page": page, "per_page": per_page,
                    "pages": max(1, (ctx["total"] + per_page - 1) // per_page)})
        return TEMPLATES.TemplateResponse(request, "log.html", ctx)

    # -------------------------------------------------- управление (админ)
    @app.post("/sync/start")
    async def sync_start(request: Request):
        require_admin(request)
        w = worker()
        if w is None or w.mode != "managed":
            raise HTTPException(status_code=409,
                                detail="Режим external: клиент запускается "
                                       "вне веб-интерфейса")
        if w.is_client_running():
            raise HTTPException(status_code=409, detail="Клиент уже запущен")
        if not w.trigger_start():
            raise HTTPException(status_code=409, detail="Не удалось запросить запуск")
        time.sleep(1.5)  # дать воркеру поднять процесс для ответа в статусе
        logger.info("Запуск клиента синхронизации из веб-интерфейса")
        return RedirectResponse("/", status_code=302)

    @app.post("/sync/stop")
    async def sync_stop(request: Request):
        require_admin(request)
        w = worker()
        if w is None or w.mode != "managed":
            raise HTTPException(status_code=409,
                                detail="Режим external: остановите клиента "
                                       "вне веб-интерфейса")
        if not w.is_client_running():
            raise HTTPException(status_code=409, detail="Клиент не запущен")
        if not w.trigger_stop():
            raise HTTPException(status_code=409, detail="Не удалось запросить остановку")
        logger.info("Остановка клиента синхронизации из веб-интерфейса")
        return RedirectResponse("/", status_code=302)

    return app


def get_worker() -> SyncWorker | None:
    return _worker


def main() -> None:
    global _worker
    import argparse

    import uvicorn

    parser = argparse.ArgumentParser(
        description="JavaSync: веб-интерфейс + управление клиентом синхронизации")
    parser.add_argument("--no-sync", action="store_true",
                        help="не запускать/не мониторить клиент (только веб-интерфейс)")
    parser.add_argument("--settings", default="settings.cfg", help="файл настроек")
    args = parser.parse_args()

    config = read_or_create_settings(args.settings)

    logging.basicConfig(level=logging.INFO,
                        format="%(asctime)s - %(levelname)s - %(name)s - %(message)s")
    mail = init_mail_logger(config, context=f"web {get_local_ip()}")
    if mail is not None:
        logging.getLogger().addHandler(MailLoggingHandler(mail))

    auth.set_db_path(str(config.get("auth_db_file", "webapp.db")))
    report = auth.ensure_auth_tables(config)
    if report.get("admin_created"):
        print("⚠ Создан пользователь admin со стандартным паролем — смените его!")

    # журнал событий веб-приложения -> таблица events
    probe_worker = build_worker(args.settings)
    store = probe_worker.store
    from sync_service import EventsLoggingHandler
    logging.getLogger().addHandler(EventsLoggingHandler(store, source="web"))

    if not args.no_sync:
        worker = probe_worker
        _worker = worker
        worker.start()
        logger.info("Сервис управления клиентом запущен (режим %s)", worker.mode)

    host = str(config.get("web_host", "0.0.0.0")).strip() or "0.0.0.0"
    port = get_int(config, "web_port", 8000) or 8000
    lan_ip = get_local_ip()
    print("=" * 60)
    print("JavaSync веб-интерфейс (FastAPI)")
    print(f"  Локально:   http://127.0.0.1:{port}/")
    print(f"  В сети LAN: http://{lan_ip}:{port}/")
    print("=" * 60)
    if mail is not None:
        mail.info("Запуск веб-интерфейса",
                  f"Адрес: http://{lan_ip}:{port}/\n"
                  f"Клиент: {'не запускается (--no-sync)' if args.no_sync else 'управляется'}")

    app = create_app(config)
    try:
        uvicorn.run(app, host=host, port=port, log_level="warning")
    finally:
        if _worker is not None:
            _worker.stop()
        if mail is not None:
            mail.info("Остановка веб-интерфейса", f"http://{lan_ip}:{port}/ остановлен")
            mail.stop()


if __name__ == "__main__":
    main()
