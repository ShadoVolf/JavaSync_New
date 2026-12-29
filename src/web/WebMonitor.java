package web;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Монитор ресурсов ПК и процесса JavaSync2 (Java 6).
 *
 * CPU процесса считается по getProcessCpuTime() (java.lang.management,
 * доступен с JDK 5): дельта процессорного времени / дельта времени между
 * снимками, нормированная на число ядер. Системный CPU и физическая RAM
 * читаются через com.sun.management.OperatingSystemMXBean рефлексией
 * (getSystemCpuLoad/getProcessCpuLoad появились в JDK 7,
 * getTotalPhysicalMemorySize — в JDK 6 от Sun/Oracle; прямые вызовы в
 * коде JDK 1.6 не компилируются). На JVM без этих методов поля получат
 * прочерк, остальное (куча JVM, load average, диски, ОС, PID) работает
 * везде.
 *
 * @author dima
 */
public class WebMonitor {

    /** Предыдущий снимок CPU-времени процесса (для дельты). */
    private static long lastCpuTime = -1;
    private static long lastWallTime = -1;

    private WebMonitor() {
    }

    /** Снимок ресурсов: система + процесс. */
    public static Map snapshot() {
        Map m = new LinkedHashMap();
        try {
            java.lang.management.OperatingSystemMXBean osBean =
                    ManagementFactory.getOperatingSystemMXBean();
            double sysLoad = -1;
            double ramTotal = -1;
            double ramFree = -1;
            int cores = Runtime.getRuntime().availableProcessors();

            // Системный CPU, RAM и CPU-время процесса — методы интерфейса
            // com.sun.management.OperatingSystemMXBean (Sun/Oracle JDK).
            // Класс реализации sun.management.* не public, поэтому ищем методы
            // на public-интерфейсе, а не на getClass(); так вызов работает
            // рефлексией на любом JDK, где интерфейс существует (JDK 6+).
            Class sunOsBean = findInterface(osBean, "com.sun.management.OperatingSystemMXBean");
            if (sunOsBean != null) {
                sysLoad = callDouble(sunOsBean, osBean, "getSystemCpuLoad");
                ramTotal = callDouble(sunOsBean, osBean, "getTotalPhysicalMemorySize");
                ramFree = callDouble(sunOsBean, osBean, "getFreePhysicalMemorySize");
            }

            // CPU процесса: дельта getProcessCpuTime() между снимками
            double procLoad = -1;
            long cpuTime = -1;
            if (sunOsBean != null) {
                cpuTime = (long) callDouble(sunOsBean, osBean, "getProcessCpuTime");
            }
            if (cpuTime >= 0) {
                long wall = System.nanoTime();
                if (lastCpuTime >= 0 && cpuTime >= lastCpuTime && wall > lastWallTime) {
                    double dtCpu = cpuTime - lastCpuTime;
                    double dtWall = wall - lastWallTime;
                    procLoad = (dtCpu / dtWall) / cores; // доля одного ядра 0..1
                }
                lastCpuTime = cpuTime;
                lastWallTime = wall;
            }

            // load average — стандартный метод java.lang.management (JDK 6+)
            double loadAvg = -1;
            try {
                loadAvg = osBean.getSystemLoadAverage();
            } catch (Throwable ignore) {
                // не поддерживается
            }

            m.put("cpu_system", pct(sysLoad));
            m.put("cpu_process", pct(procLoad));
            m.put("cpu_cores", String.valueOf(cores));
            m.put("load_average", loadAvg < 0 ? "—" : fmt2(loadAvg));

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
                m.put("ram_used_pct", pct((ramTotal - ramFree) / ramTotal));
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

    /**
     * Ищет у бина интерфейс с заданным именем (например,
     * com.sun.management.OperatingSystemMXBean). Возвращает null, если JVM
     * его не реализует (например, не Sun/Oracle).
     */
    private static Class findInterface(Object bean, String name) {
        Class[] all = getAllInterfaces(bean.getClass());
        for (int i = 0; i < all.length; i++) {
            if (all[i].getName().equals(name)) {
                return all[i];
            }
        }
        return null;
    }

    /** Все интерфейсы класса, включая унаследованные. */
    private static Class[] getAllInterfaces(Class c) {
        java.util.Set set = new java.util.LinkedHashSet();
        for (Class k = c; k != null; k = k.getSuperclass()) {
            Class[] ifaces = k.getInterfaces();
            for (int i = 0; i < ifaces.length; i++) {
                collectInterfaces(ifaces[i], set);
            }
        }
        return (Class[]) set.toArray(new Class[set.size()]);
    }

    private static void collectInterfaces(Class c, java.util.Set set) {
        if (set.add(c)) {
            Class[] parents = c.getInterfaces();
            for (int i = 0; i < parents.length; i++) {
                collectInterfaces(parents[i], set);
            }
        }
    }

    /**
     * Вызывает метод без аргументов, возвращающий double или long, через
     * рефлексию. Возвращает -1, если метода нет или вызов не удался.
     */
    private static double callDouble(Class c, Object target, String method) {
        try {
            java.lang.reflect.Method mtd = c.getMethod(method, new Class[0]);
            Object r = mtd.invoke(target, new Object[0]);
            if (r instanceof Number) {
                return ((Number) r).doubleValue();
            }
        } catch (Throwable ignore) {
            // метод отсутствует в этой JVM
        }
        return -1;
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

    private static String gb(double bytes) {
        return String.format("%.1f", bytes / 1073741824.0);
    }

    private static String fmt2(double v) {
        return String.format("%.2f", v);
    }
}
