package web;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Монитор ресурсов ПК и процесса JavaSync2 (Java 6).
 *
 * CPU системы/процесса и память берены через com.sun.management.OperatingSystemMXBean
 * (входит в JDK 6 от Sun/Oracle). На не-Sun JVM значения будут недоступны
 * (возвращается прочерк), остальное (память JVM, диски, ОС, PID) работает везде.
 *
 * @author dima
 */
public class WebMonitor {

    private WebMonitor() {
    }

    /** Снимок ресурсов: система + процесс. */
    public static Map snapshot() {
        Map m = new LinkedHashMap();
        try {
            Object osBean = ManagementFactory.getOperatingSystemMXBean();
            double sysLoad = -1;
            double procLoad = -1;
            long ramTotal = -1;
            long ramFree = -1;
            double loadAvg = -1;
            int cores = Runtime.getRuntime().availableProcessors();
            if (osBean instanceof com.sun.management.OperatingSystemMXBean) {
                com.sun.management.OperatingSystemMXBean om =
                        (com.sun.management.OperatingSystemMXBean) osBean;
                sysLoad = om.getSystemCpuLoad();
                procLoad = om.getProcessCpuLoad();
                try {
                    ramTotal = om.getTotalPhysicalMemorySize();
                    ramFree = om.getFreePhysicalMemorySize();
                } catch (Throwable ignore) {
                    // JVM без данных о RAM
                }
            }
            // getSystemLoadAverage есть в java.lang.management.OperatingSystemMXBean (Java 6+)
            try {
                java.lang.management.OperatingSystemMXBean lm =
                        (java.lang.management.OperatingSystemMXBean) osBean;
                loadAvg = lm.getSystemLoadAverage();
            } catch (Throwable ignore) {
                // не поддерживается
            }
            m.put("cpu_system", pct(sysLoad));
            m.put("cpu_process", pct(procLoad));
            m.put("cpu_cores", String.valueOf(cores));
            m.put("load_average", loadAvg < 0 ? "—" : String.valueOf(loadAvg));

            // Память процесса (куча JVM)
            Runtime rt = Runtime.getRuntime();
            long heapUsed = rt.totalMemory() - rt.freeMemory();
            long heapMax = rt.maxMemory();
            m.put("heap_used_mb", mb(heapUsed));
            m.put("heap_max_mb", mb(heapMax));
            m.put("heap_pct", pct(heapMax <= 0 ? -1 : (double) heapUsed / heapMax));

            // Память системы (RAM)
            if (ramTotal > 0) {
                m.put("ram_total_gb", gb(ramTotal));
                m.put("ram_free_gb", gb(ramFree));
                m.put("ram_used_pct", pct((double) (ramTotal - ramFree) / ramTotal));
            } else {
                m.put("ram_total_gb", "—");
                m.put("ram_free_gb", "—");
                m.put("ram_used_pct", "—");
            }

            // Диски: рабочий каталог (каталог станции) + все корни
            Map disks = new LinkedHashMap();
            File workdir = new File(System.getProperty("user.dir", "."));
            addDisk(disks, workdir.exists() ? workdir.getAbsoluteFile() : new File("."));
            File[] roots = File.listRoots();
            for (int i = 0; i < roots.length; i++) {
                if (!disks.containsKey(roots[i].getPath())) {
                    addDisk(disks, roots[i]);
                }
            }
            m.put("disks", disks);
            m.put("disk_summary", diskSummary(disks));

            m.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
            m.put("java", "Java " + System.getProperty("java.version"));
            m.put("pid", ManagementFactory.getRuntimeMXBean().getName());
        } catch (Exception ex) {
            m.put("error", String.valueOf(ex));
        }
        return m;
    }

    private static void addDisk(Map disks, File d) {
        try {
            Map info = new LinkedHashMap();
            info.put("total_gb", gb(d.getTotalSpace()));
            info.put("free_gb", gb(d.getFreeSpace()));
            info.put("used_pct", pct(d.getTotalSpace() <= 0 ? -1
                    : (double) (d.getTotalSpace() - d.getFreeSpace()) / d.getTotalSpace()));
            disks.put(d.getPath(), info);
        } catch (Exception ignore) {
            // диск недоступен — пропускаем
        }
    }

    /** Сводка дисков: "C:\: свободно 120.3 из 500.1 ГБ; ..." */
    public static String diskSummary(Map disks) {
        StringBuffer b = new StringBuffer();
        for (Iterator it = disks.entrySet().iterator(); it.hasNext();) {
            Map.Entry e = (Map.Entry) it.next();
            if (b.length() > 0) {
                b.append("; ");
            }
            b.append(String.valueOf(e.getKey()));
            if (e.getValue() instanceof Map) {
                Map info = (Map) e.getValue();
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

    private static String gb(long bytes) {
        return String.format("%.1f", bytes / 1073741824.0);
    }
}
