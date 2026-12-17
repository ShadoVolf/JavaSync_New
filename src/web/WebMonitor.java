package web;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Монитор ресурсов ПК и процесса JavaSync2 (Java 17).
 *
 * Использует com.sun.management.OperatingSystemMXBean ( JDK built-in) :
 * CPU системы и процесса, память кучи/процесса, диск (по рабочему каталогу).
 * Вызывается из /api/status — обновляется тем же fetch-циклом Обзора (10 с).
 *
 * @author dima
 */
public final class WebMonitor {

    private WebMonitor() {
    }

    /** Снимок ресурсов: система + процесс. */
    public static Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            // CPU системы: доли занятости 0..1
            double sysLoad = os.getSystemCpuLoad();
            m.put("cpu_system", pct(sysLoad));
            // CPU процесса: нормируем на число ядер
            double procLoad = os.getProcessCpuLoad();
            m.put("cpu_process", pct(procLoad));
            m.put("cpu_cores", Runtime.getRuntime().availableProcessors());
            m.put("load_average", String.format("%.2f", os.getSystemLoadAverage()));

            // Память процесса (куча JVM)
            var rt = Runtime.getRuntime();
            long heapUsed = rt.totalMemory() - rt.freeMemory();
            long heapMax = rt.maxMemory();
            m.put("heap_used_mb", mb(heapUsed));
            m.put("heap_max_mb", mb(heapMax));
            m.put("heap_pct", pct(heapMax <= 0 ? -1 : (double) heapUsed / heapMax));
            // Полная память процесса (вся JVM)
            m.put("proc_total_mb", mb(os.getCommittedVirtualMemorySize() > 0
                    ? os.getCommittedVirtualMemorySize() : rt.totalMemory()));

            // Память системы (RAM)
            long ramTotal = os.getTotalMemorySize();
            long ramFree = os.getFreeMemorySize();
            m.put("ram_total_gb", String.format("%.1f", ramTotal / 1073741824.0));
            m.put("ram_free_gb", String.format("%.1f", ramFree / 1073741824.0));
            m.put("ram_used_pct", pct(ramTotal <= 0 ? -1 : (double) (ramTotal - ramFree) / ramTotal));

            // Диски: рабочий каталог (каталог станции) + все корни
            Map<String, Object> disks = new LinkedHashMap<>();
            File workdir = new File(System.getProperty("user.dir", "."));
            addDisk(disks, workdir.exists() ? workdir.getAbsoluteFile() : new File("."));
            for (File root : File.listRoots()) {
                String key = root.getPath();
                if (!disks.containsKey(key)) {
                    addDisk(disks, root);
                }
            }
            m.put("disks", disks);

            m.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
            m.put("java", "Java " + System.getProperty("java.version"));
            m.put("pid", ManagementFactory.getRuntimeMXBean().getName());

            // Сводка дисков одной строкой для JS-обновления Обзора
            m.put("disk_summary", diskSummary(disks));
        } catch (Exception ex) {
            m.put("error", String.valueOf(ex));
        }
        return m;
    }

    private static void addDisk(Map<String, Object> disks, File d) {
        try {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("total_gb", String.format("%.1f", d.getTotalSpace() / 1073741824.0));
            info.put("free_gb", String.format("%.1f", d.getFreeSpace() / 1073741824.0));
            info.put("used_pct", pct(d.getTotalSpace() <= 0 ? -1
                    : (double) (d.getTotalSpace() - d.getFreeSpace()) / d.getTotalSpace()));
            disks.put(d.getPath(), info);
        } catch (Exception ignore) {
            // диск недоступен — пропускаем
        }
    }

    /** Сводка дисков: "C:\: свободно 120.3 из 500.1 ГБ; D:\: ..." */
    private static String diskSummary(Map<String, Object> disks) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Object> e : disks.entrySet()) {
            if (b.length() > 0) {
                b.append("; ");
            }
            b.append(e.getKey());
            if (e.getValue() instanceof Map<?, ?> info) {
                b.append(": свободно ").append(info.get("free_gb")).append(" из ")
                        .append(info.get("total_gb")).append(" ГБ (занято ")
                        .append(info.get("used_pct")).append(")");
            }
        }
        return b.toString();
    }

    private static String pct(double ratio) {
        if (ratio < 0) {
            return "—";
        }
        return String.format("%.0f%%", Math.min(1.0, ratio) * 100);
    }

    private static String mb(long bytes) {
        return String.format("%.1f", bytes / 1048576.0);
    }
}
