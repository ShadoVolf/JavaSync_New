package web;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;

import javasync2.ClassConstants;
import javasync2.LocalRegSettings;

/**
 * Скачивание и загрузка файлов каталогов клиента (Java 1.6, без внешних
 * библиотек) — страницы «Файлы» web-интерфейса JavaSync2.
 *
 * Каталоги берутся из опций программы (RegSettings.json / опции с сервера,
 * тот же источник, что у страниц «Файлы»/«Конфигурация»): если ключа в
 * настройках нет — вкладки каталога на странице не будет.
 *
 * Скачивание (GET /files/download?dir=&lt;ключ&gt;&amp;name=&lt;имя&gt;):
 *   - файл читается из НАСТРОЕННОГО каталога, «..» и разделители путей в
 *     имени пресекаются (отдаётся только файл лежащий непосредственно в
 *     каталоге);
 *   - расширение файла должно входить в белый список DOWNLOAD_EXT
 *     (профили установок, замеры, архивы, оригиналы — по расширениям
 *     фильтров синхронизации .mdb/.qcc/.dat и их архивных копий).
 *
 * Загрузка в SetupFileDirectory (POST /files/upload, multipart/form-data):
 *   - поле file: содержимое файла пишется В КАТАЛОГ НАСТРОЕК установки;
 *   - имя берется из multipart-имени файла, опасные символы вырезаются;
 *   - при совпадении имени существующий файл перезаписывается;
 *   - расширение должно входить в тот же белый список;
 *   - только для роли Администратора (см. WebRoutes);
 *
 * Ответ при ошибке — текст с кодом 4xx (страница «Файлы» показывает его
 * пользователю), при успехе скачивания — файл с Content-Disposition.
 *
 * @author dima
 */
public class WebFileTransfer {

    private WebFileTransfer() {
    }

    /** Директории, из которых доступно скачивание: ключ опции + подпись. */
    static final String[][] DIRS = {
        {"RunFileDirectory", "Очередь измерений"},
        {"SetupFileDirectory", "Настройки/профили"},
        {"ArchiveLocalDirectory", "Локальный архив"},
        {"CalibratonDirectory", "Калибровки"},
        {"OptionsFileDirectory", "Файлы опций"},
        {"OriginalFilesDirectory", "Оригиналы файлов"},
        {"MeasureFilesDirectory", "Обработанные замеры"}
    };

    /**
     * Белый список расширений для скачивания/загрузки: профили и файлы
     * данных установок (SetupFiltr ".+\\.qcc", Filtr ".+\\.mdb",
     * CallibrationFiltr ".+\\.dat"), температурные профили, файлы опций,
     * а также их архивы (локальный архив хранит ZIP), скриншоты и Excel.
     */
    static final String[] DOWNLOAD_EXT = {
        // профили установок (SetupFiltr)
        "qcc", "mct", "mdl", "rpt", "set", "st8", "stp", "prn",
        // замеры / файлы данных (Filtr)
        "mdb", "dat", "csv", "txt", "log",
        // температурные профили и файлы опций
        "tpr", "xml", "json", "ini", "cfg",
        // архивы и выгрузки (ArchiveLocalDirectory, OriginalFiles, MeasureFiles)
        "zip", "rar", "7z",
        "xls", "xlsx",
        "png", "jpg", "jpeg", "bmp"
    };

    /** Тот же список для страницы (подпись для пользователя). */
    static String extListForPage() {
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < DOWNLOAD_EXT.length; i++) {
            if (b.length() > 0) {
                b.append(", ");
            }
            b.append(".").append(DOWNLOAD_EXT[i]);
        }
        return b.toString();
    }

    /** Опции программы (RegSettings.json -> опции с сервера), может быть null. */
    static HashMap currentOptions() {
        HashMap opts = LocalRegSettings.getOptions();
        if (opts == null) {
            opts = ClassConstants.get_Options();
        }
        return opts;
    }

    /** Ключ каталога известен (есть в DIRS)? */
    static boolean knownDirKey(String key) {
        for (int i = 0; i < DIRS.length; i++) {
            if (DIRS[i][0].equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Подпись каталога по ключу (для сообщений). */
    static String dirTitle(String key) {
        for (int i = 0; i < DIRS.length; i++) {
            if (DIRS[i][0].equals(key)) {
                return DIRS[i][1];
            }
        }
        return key;
    }

    /**
     * Путь настроенного каталога по ключу опции; null — каталог не настроен.
     */
    static File dirByKey(String key) {
        if (key == null || !knownDirKey(key)) {
            return null;
        }
        HashMap opts = currentOptions();
        if (opts == null) {
            return null;
        }
        Object v = opts.get(key);
        if (v == null) {
            return null;
        }
        String p = String.valueOf(v).trim();
        if (p.length() == 0 || "null".equals(p)) {
            return null;
        }
        return new File(p);
    }

    /** Расширение файла (без точки, нижний регистр); "" — нет расширения. */
    static String extOf(String name) {
        if (name == null) {
            return "";
        }
        int i = name.lastIndexOf('.');
        if (i < 0 || i == name.length() - 1) {
            return "";
        }
        return name.substring(i + 1).trim().toLowerCase();
    }

    /** Разрешено ли расширение белым списком. */
    static boolean extAllowed(String name) {
        String e = extOf(name);
        if (e.length() == 0) {
            return false;
        }
        for (int i = 0; i < DOWNLOAD_EXT.length; i++) {
            if (DOWNLOAD_EXT[i].equals(e)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Имя файла безопасно: без разделителей пути, «..» и пустоты; null иначе.
     */
    static String safeName(String name) {
        if (name == null) {
            return null;
        }
        String s = name.trim();
        if (s.length() == 0 || s.equals(".") || s.equals("..")
                || s.indexOf('/') >= 0 || s.indexOf('\\') >= 0
                || s.indexOf(':') >= 0 || s.indexOf('\0') >= 0) {
            return null;
        }
        return s;
    }

    /** MIME-тип по расширению (минимум для скачивания). */
    static String mimeOf(String name) {
        String e = extOf(name);
        if ("png".equals(e)) {
            return "image/png";
        }
        if ("jpg".equals(e) || "jpeg".equals(e)) {
            return "image/jpeg";
        }
        if ("bmp".equals(e)) {
            return "image/bmp";
        }
        if ("zip".equals(e)) {
            return "application/zip";
        }
        if ("rar".equals(e)) {
            return "application/x-rar-compressed";
        }
        if ("7z".equals(e)) {
            return "application/x-7z-compressed";
        }
        if ("xls".equals(e)) {
            return "application/vnd.ms-excel";
        }
        if ("xlsx".equals(e)) {
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }
        if ("txt".equals(e) || "log".equals(e) || "csv".equals(e)) {
            return "text/plain; charset=utf-8";
        }
        return "application/octet-stream";
    }

    // ------------------------------------------------------------- скачивание

    /**
     * GET /files/download?dir=КЛЮЧ&name=ИМЯ: отдаёт файл из настроенного
     * каталога с Content-Disposition attachment. Ошибки — текст 4xx.
     */
    static void download(HttpExchange t, Map<String, String> q) throws IOException {
        String dirKey = q.get("dir");
        String name = q.get("name");
        String err = null;
        File dir = null;
        if (dirKey == null || dirKey.length() == 0) {
            err = "Не указан каталог (параметр dir)";
        } else if (!knownDirKey(dirKey)) {
            err = "Неизвестный каталог: " + dirKey;
        } else if ((dir = dirByKey(dirKey)) == null) {
            err = "Каталог «" + dirTitle(dirKey) + "» не настроен в опциях программы";
        } else if (!dir.isDirectory()) {
            err = "Каталог «" + dirTitle(dirKey) + "» недоступен: " + dir;
        } else if ((name = safeName(name)) == null) {
            err = "Некорректное имя файла";
        } else if (!extAllowed(name)) {
            err = "Расширение файла «" + name + "» не входит в список разрешённых для скачивания: "
                    + extListForPage();
        }
        if (err != null) {
            WebRoutes.out(t, 400, "text/plain; charset=utf-8", err.getBytes("UTF-8"));
            WebServer.STATUS.log("WARN", "Скачивание файла отклонено: " + err,
                    "File download rejected: " + err);
            return;
        }
        File f = new File(dir, name);
        if (!f.isFile()) {
            WebRoutes.out(t, 404, "text/plain; charset=utf-8",
                    ("Файл не найден: " + name + " (каталог «" + dirTitle(dirKey) + "»)").getBytes("UTF-8"));
            return;
        }
        long len = f.length();
        // Content-Disposition: attachment — браузер сохраняет файл, а не
        // пытается открыть; имя кодируем RFC 5987 (кириллица в UTF-8)
        String cd = "attachment; filename=\"" + asciiName(name) + "\"; filename*=UTF-8''"
                + WebRoutes.urlEncode(name);
        t.getResponseHeaders().set("Content-Type", mimeOf(name));
        t.getResponseHeaders().set("Content-Disposition", cd);
        t.sendResponseHeaders(200, len == 0 ? -1 : len);
        OutputStream os = t.getResponseBody();
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    os.write(buf, 0, n);
                }
            } finally {
                in.close();
            }
        } finally {
            os.close();
        }
        WebServer.STATUS.log("INFO", "Скачан файл " + name + " из каталога «"
                + dirTitle(dirKey) + "» (" + WebServer.fmtBytes(len) + ")",
                "File " + name + " downloaded from " + dirTitle(dirKey));
    }

    /** ASCII-имя для filename="" (fallback часть Content-Disposition). */
    static String asciiName(String name) {
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= 32 && c < 127) {
                b.append(c == '"' ? '_' : c);
            } else {
                b.append('_');
            }
        }
        return b.length() == 0 ? "file" : b.toString();
    }

    // ------------------------------------------------------------- загрузка

    /** Результат разбора multipart-тела. */
    static class MultipartFile {

        byte[] data;
        String fileName;
        String field;
    }

    /**
     * Разбор multipart/form-data (кодирование заголовка и тела — единое,
     * как его присылает браузер; RFC 2387/7578). Выделяет части и в поле
     * с файлом — имя файла и содержимое. Файлы больше MAX_UPLOAD_MB не
     * возвращаются (ошибка вызывающему).
     */
    static MultipartFile parseMultipart(HttpExchange t) throws IOException {
        java.io.InputStream is = t.getRequestBody();
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) {
            body.write(buf, 0, n);
            if (body.size() > MAX_UPLOAD_BYTES + 65536) {
                throw new IOException("Тело загрузки превышает " + MAX_UPLOAD_MB + " МБ");
            }
        }
        String contentType = WebRoutes.header(t, "Content-Type");
        int semi = contentType.indexOf(';');
        if (semi < 0 || !contentType.substring(0, semi).trim().equalsIgnoreCase("multipart/form-data")) {
            return null;
        }
        String boundary = null;
        // boundary=... или boundary="..." в параметрах Content-Type
        String[] params = contentType.substring(semi + 1).split(";");
        for (int i = 0; i < params.length; i++) {
            String p = params[i].trim();
            String low = p.toLowerCase();
            if (low.startsWith("boundary=")) {
                boundary = p.substring(9).trim();
                if (boundary.startsWith("\"") && boundary.endsWith("\"") && boundary.length() >= 2) {
                    boundary = boundary.substring(1, boundary.length() - 1);
                }
                break;
            }
        }
        if (boundary == null || boundary.length() == 0) {
            return null;
        }
        byte[] delim = ("--" + boundary).getBytes("UTF-8");
        List<int[]> parts = new ArrayList<int[]>(); // {start, end} тела каждой части
        int pos = indexOf(body, delim, 0);
        while (pos >= 0) {
            int after = pos + delim.length;
            // terminator "--" -> конец
            if (startsWith(body, after, "--")) {
                break;
            }
            // после boundary: CRLF, затем заголовки до CRLFCRLF
            int headEnd = indexOf(body, "\r\n\r\n".getBytes("UTF-8"), after);
            if (headEnd < 0) {
                break;
            }
            int dataStart = headEnd + 4;
            int next = indexOf(body, delim, dataStart);
            int dataEnd = (next >= 0) ? next - 2 : body.size(); // минус CRLF перед boundary
            if (dataEnd >= dataStart) {
                parts.add(new int[]{dataStart, dataEnd, headEnd, after});
            }
            pos = next;
        }
        MultipartFile result = new MultipartFile();
        for (int i = 0; i < parts.size(); i++) {
            int[] p = parts.get(i);
            String head = new String(body.toByteArray(), p[3], p[2] - p[3], "UTF-8");
            String disp = headerValue(head, "Content-Disposition");
            if (disp == null) {
                continue;
            }
            String field = paramValue(disp, "name");
            String fileName = paramValue(disp, "filename");
            if (fileName != null) { // часть с файлом (filename может быть пустым — пропуск)
                if (fileName.length() > 0 && p[1] - p[0] <= MAX_UPLOAD_BYTES) {
                    result.field = field;
                    result.fileName = fileName;
                    result.data = new byte[p[1] - p[0]];
                    System.arraycopy(body.toByteArray(), p[0], result.data, 0, result.data.length);
                    return result;
                }
            }
        }
        return null;
    }

    /** Максимум размера загружаемого файла (МБ). */
    static final int MAX_UPLOAD_MB = 50;
    static final long MAX_UPLOAD_BYTES = MAX_UPLOAD_MB * 1024L * 1024L;

    /** Поиск подстроки в байтовом массиве (bytes -> indexOf). */
    static int indexOf(java.io.ByteArrayOutputStream hay, byte[] needle, int from) {
        byte[] h = hay.toByteArray();
        if (needle.length == 0 || h.length < needle.length) {
            return -1;
        }
        int last = h.length - needle.length;
        for (int i = Math.max(0, from); i <= last; i++) {
            int j = 0;
            while (j < needle.length && h[i + j] == needle[j]) {
                j++;
            }
            if (j == needle.length) {
                return i;
            }
        }
        return -1;
    }

    static boolean startsWith(java.io.ByteArrayOutputStream hay, int off, String prefix) {
        byte[] h = hay.toByteArray();
        byte[] p = prefix.getBytes();
        if (off < 0 || off + p.length > h.length) {
            return false;
        }
        for (int i = 0; i < p.length; i++) {
            if (h[off + i] != p[i]) {
                return false;
            }
        }
        return true;
    }

    /** Значение заголовка части multipart (Content-Disposition: form-data; ...). */
    static String headerValue(String head, String name) {
        String[] lines = head.split("\r\n");
        String lowName = name.toLowerCase();
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            int c = l.indexOf(':');
            if (c <= 0 || !l.substring(0, c).trim().toLowerCase().equals(lowName)) {
                continue;
            }
            return l.substring(c + 1).trim();
        }
        return null;
    }

    /** Параметр из Content-Disposition: name="..." / filename="...". */
    static String paramValue(String disp, String param) {
        if (disp == null) {
            return null;
        }
        String low = disp.toLowerCase();
        String key = param.toLowerCase() + "=\"";
        int i = low.indexOf(key);
        if (i >= 0) {
            int j = low.indexOf('"', i + key.length());
            if (j > 0) {
                return disp.substring(i + key.length(), j);
            }
        }
        // без кавычек: filename=abc
        key = param.toLowerCase() + "=";
        i = low.indexOf(key);
        if (i >= 0) {
            int j = low.indexOf(';', i + key.length());
            String v = disp.substring(i + key.length(), j < 0 ? disp.length() : j).trim();
            return v.length() == 0 ? null : v;
        }
        return null;
    }

    /**
     * POST /files/upload (multipart/form-data, поле file): запись файла в
     * каталог настроек установки (SetupFileDirectory). При совпадении имени
     * существующий файл перезаписывается. Возвращает текст результата и
     * HTTP-код.
     */
    static String[] upload(Map<String, String> q, HttpExchange t) {
        try {
            if (q.get("dir") == null || !"SetupFileDirectory".equals(q.get("dir"))) {
                return new String[]{"400", "Загрузка возможна только в каталог «Настройки/профили» (SetupFileDirectory)"};
            }
            File dir = dirByKey("SetupFileDirectory");
            if (dir == null) {
                return new String[]{"400", "Каталог «Настройки/профили» не настроен в опциях программы (SetupFileDirectory)"};
            }
            if (!dir.isDirectory()) {
                return new String[]{"400", "Каталог «Настройки/профили» недоступен: " + dir};
            }
            MultipartFile mf = parseMultipart(t);
            if (mf == null || mf.fileName == null || mf.fileName.length() == 0) {
                return new String[]{"400", "Файл не получен (поле file пустое или формат multipart повреждён)"};
            }
            if (mf.data.length > MAX_UPLOAD_BYTES) {
                return new String[]{"400", "Файл больше " + MAX_UPLOAD_MB + " МБ"};
            }
            String name = mf.fileName;
            // браузеры присылают полный путь (C:\...\x.qcc) — берём имя
            int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
            if (slash >= 0) {
                name = name.substring(slash + 1);
            }
            name = safeName(name);
            if (name == null) {
                return new String[]{"400", "Некорректное имя файла"};
            }
            if (!extAllowed(name)) {
                return new String[]{"400", "Расширение «" + extOf(name) + "» не входит в список разрешённых: "
                        + extListForPage()};
            }
            File out = new File(dir, name);
            boolean existed = out.isFile();
            FileOutputStream fos = new FileOutputStream(out);
            try {
                fos.write(mf.data);
            } finally {
                fos.close();
            }
            WebServer.STATUS.log("INFO", (existed ? "Перезаписан" : "Загружен") + " файл " + name
                    + " в каталог «Настройки/профили» (" + WebServer.fmtBytes(mf.data.length) + ")",
                    (existed ? "Overwritten" : "Uploaded") + " " + name + " to SetupFileDirectory");
            return new String[]{"200", "Файл " + name + " (" + WebServer.fmtBytes(mf.data.length) + ") "
                    + (existed ? "перезаписан в" : "записан в") + " каталог «Настройки/профили»: " + dir
                    + ". Файл подхватится следующим циклом синхронизации настроек."};
        } catch (Throwable ex) {
            return new String[]{"500", "Ошибка загрузки: " + ex};
        }
    }

    /** Каталоги для страницы «Файлы» (только настроенные и существующие). */
    static List<String[]> configuredDirs() {
        List<String[]> res = new ArrayList<String[]>();
        for (int i = 0; i < DIRS.length; i++) {
            File d = dirByKey(DIRS[i][0]);
            if (d != null && d.isDirectory()) {
                res.add(new String[]{DIRS[i][0], DIRS[i][1], d.getPath()});
            }
        }
        return res;
    }

    /** Скачивание доступно (хотя бы один настроенный каталог)? */
    static boolean downloadsAvailable() {
        return !configuredDirs().isEmpty();
    }
}
