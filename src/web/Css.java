package web;

/**
 * Статический CSS web-интерфейса (по образцу TCH2200), Java 17 text block.
 * Тёмная/светлая тема через [data-theme] и CSS-переменные;
 * переключатель — кнопка в topbar, выбор хранится в localStorage.
 *
 * @author dima
 */
public final class Css {

    public static final String STYLE = """
            /* JavaSync2 web interface (Java 17) — темы: light/dark через [data-theme] */
            :root, [data-theme="light"] {
              --bg: #f2f5f9; --panel: #ffffff; --border: #dfe5ee; --text: #1c2733;
              --muted: #64748b; --accent: #1565c0; --accent-dark: #0d47a1;
              --danger: #c62828; --ok: #2e7d32; --admin: #7b1fa2; --radius: 10px;
              --table-hover: #f6f9fc; --shadow: rgba(16,42,67,.12);
              --badge-info-bg: #e3f2fd; --badge-err-bg: #fdecea;
            }
            [data-theme="dark"] {
              --bg: #0f172a; --panel: #1e293b; --border: #334155; --text: #e2e8f0;
              --muted: #94a3b8; --accent: #3b82f6; --accent-dark: #60a5fa;
              --danger: #ef4444; --ok: #22c55e; --admin: #a855f7; --radius: 10px;
              --table-hover: #263449; --shadow: rgba(0,0,0,.5);
              --badge-info-bg: #1e3a5f; --badge-err-bg: #3b1e22;
            }
            * { box-sizing: border-box; }
            html, body { margin: 0; padding: 0; }
            body { font-family: -apple-system, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif; background: var(--bg); color: var(--text); font-size: 14px; line-height: 1.45; transition: background .25s, color .25s; }
            a { color: var(--accent); text-decoration: none; }
            a:hover { text-decoration: underline; }
            .topbar { display: flex; align-items: center; gap: 24px; background: #102a43; color: #fff; padding: 10px 24px; flex-wrap: wrap; }
            [data-theme="dark"] .topbar { background: #0b1220; }
            .brand { font-size: 20px; font-weight: 700; letter-spacing: .5px; display: flex; align-items: baseline; gap: 10px; }
            .brand-sub { font-size: 12px; font-weight: 400; color: #9fb3c8; }
            .nav { display: flex; gap: 6px; flex: 1; flex-wrap: wrap; }
            .nav a { color: #d9e2ec; padding: 6px 14px; border-radius: 8px; font-weight: 500; }
            .nav a:hover { background: rgba(255,255,255,.08); text-decoration: none; }
            .nav a.active { background: rgba(255,255,255,.16); color: #fff; }
            .userbox { display: flex; align-items: center; gap: 10px; color: #d9e2ec; }
            .username { font-weight: 600; color: #fff; }
            main { max-width: 1400px; margin: 0 auto; padding: 24px; }
            .login-wrap { display: flex; justify-content: center; padding-top: 8vh; }
            .page-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 18px; gap: 12px; flex-wrap: wrap; }
            .page-head h1 { font-size: 22px; margin: 0; }
            .muted { color: var(--muted); font-size: 15px; font-weight: 400; }
            .cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 14px; margin-bottom: 18px; }
            .card { background: var(--panel); border: 1px solid var(--border); border-radius: var(--radius); padding: 16px 18px; text-align: center; }
            .card-value { font-size: 26px; font-weight: 700; color: var(--accent-dark); }
            .card-label { color: var(--muted); font-size: 12px; margin-top: 4px; text-transform: uppercase; letter-spacing: .4px; }
            .panel { background: var(--panel); border: 1px solid var(--border); border-radius: var(--radius); padding: 16px 18px; margin-bottom: 18px; overflow-x: auto; }
            .panel-head { font-weight: 700; margin-bottom: 10px; display: flex; justify-content: space-between; align-items: center; }
            .two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 18px; }
            @media (max-width: 1000px) { .two-col { grid-template-columns: 1fr; } }
            .table { width: 100%; border-collapse: collapse; }
            .table th, .table td { padding: 7px 10px; border-bottom: 1px solid var(--border); text-align: left; vertical-align: top; }
            .table th { color: var(--muted); font-size: 12px; text-transform: uppercase; letter-spacing: .4px; white-space: nowrap; }
            .table tbody tr:hover { background: var(--table-hover); }
            td.empty { text-align: center; color: var(--muted); padding: 24px 0; }
            .nowrap { white-space: nowrap; }
            .kv { width: 100%; border-collapse: collapse; }
            .kv td { padding: 6px 10px; border-bottom: 1px solid var(--border); }
            .kv td:first-child { color: var(--muted); width: 260px; }
            .text-error { color: var(--danger); font-weight: 600; }
            .text-ok { color: var(--ok); font-weight: 600; }
            .badge { padding: 3px 10px; border-radius: 999px; font-size: 11px; font-weight: 700; letter-spacing: .3px; }
            .badge-admin { background: var(--admin); color: #fff; }
            .badge-operator { background: #00695c; color: #fff; }
            .badge-error { background: var(--badge-err-bg); color: var(--danger); }
            .badge-info { background: var(--badge-info-bg); color: var(--accent-dark); }
            .badge-ok { background: var(--ok); color: #fff; }
            .filters { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; background: var(--panel); border: 1px solid var(--border); border-radius: var(--radius); padding: 12px 14px; margin-bottom: 16px; }
            .filters select, .filters input, .filters button { font: inherit; }
            .filters select, .filters input { border: 1px solid var(--border); border-radius: 8px; padding: 7px 10px; background: var(--panel); color: var(--text); min-width: 90px; }
            .filters a { padding: 6px 12px; border-radius: 8px; background: var(--table-hover); }
            .filters a.active { background: var(--accent); color: #fff; }
            label { display: block; margin: 12px 0 4px; font-weight: 600; font-size: 13px; }
            .login-card input { width: 100%; border: 1px solid var(--border); border-radius: 8px; padding: 10px 12px; font: inherit; background: var(--panel); color: var(--text); }
            .btn { display: inline-block; border: none; border-radius: 8px; padding: 8px 16px; font: inherit; font-weight: 600; cursor: pointer; text-align: center; background: var(--panel); color: var(--text); border: 1px solid var(--border); }
            .btn:hover { text-decoration: none; filter: brightness(1.08); }
            .btn-primary { background: var(--accent); color: #fff; border-color: var(--accent); }
            .btn-danger { background: var(--danger); color: #fff; border-color: var(--danger); }
            .btn-ghost { background: transparent; color: var(--accent); border: 1px solid var(--border); }
            .btn-small { padding: 5px 12px; font-size: 12px; }
            .btn-block { width: 100%; margin-top: 16px; }
            .alert { border-radius: 8px; padding: 10px 14px; margin-bottom: 14px; }
            .alert-error { background: var(--badge-err-bg); color: var(--danger); border: 1px solid var(--danger); }
            .alert-ok { background: rgba(46,125,50,.12); color: var(--ok); border: 1px solid var(--ok); }
            .login-card { background: var(--panel); border: 1px solid var(--border); border-radius: 14px; padding: 34px 36px; width: 360px; box-shadow: 0 10px 30px var(--shadow); }
            .login-logo { font-size: 28px; font-weight: 800; color: var(--accent-dark); letter-spacing: 1px; }
            .login-sub { color: var(--muted); margin: 4px 0 18px; }
            .login-note { margin-top: 18px; color: var(--muted); font-size: 12px; text-align: center; }
            .pager { display: flex; align-items: center; gap: 12px; margin: 4px 0 24px; }
            .pager-info { color: var(--muted); font-size: 13px; }
            .progress { height: 8px; background: var(--table-hover); border-radius: 4px; overflow: hidden; margin-top: 6px; }
            .progress-bar { height: 100%; background: var(--accent); border-radius: 4px; }
            /* Настройки: таблица редактирования */
            .opts input[type="text"] { width: 100%; border: 1px solid var(--border); border-radius: 6px; padding: 6px 10px; font: inherit; background: var(--panel); color: var(--text); }
            .opts input:focus { outline: 2px solid var(--accent); border-color: var(--accent); }
            .opts .changed { background: rgba(21,101,192,.08); }
            .theme-toggle { background: rgba(255,255,255,.1); color: #fff; border: 1px solid rgba(255,255,255,.2); border-radius: 8px; padding: 4px 12px; cursor: pointer; font: inherit; font-size: 13px; }
            footer { padding: 20px; text-align: center; color: var(--muted); font-size: 12px; }
            """;

    /** JS переключения темы (вставляется на все страницы). */
    public static final String THEME_JS = """
            <script>
            (function(){
              var t = localStorage.getItem('theme') || 'light';
              document.documentElement.setAttribute('data-theme', t);
              window.toggleTheme = function(){
                t = (t === 'light') ? 'dark' : 'light';
                localStorage.setItem('theme', t);
                document.documentElement.setAttribute('data-theme', t);
              };
            })();
            </script>
            """;
}
