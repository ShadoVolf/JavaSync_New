package javasync2;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Хуки web-интерфейса для клиента JavaSync2 (ветка web-advanced-java17):
 * статистика циклов и запрос внеочередной синхронизации с кнопки «Обзор».
 *
 * Класс компилируется с javasync2 (общий для всей ветки) и не тянет
 * зависимостей web-пакета, чтобы клиент мог собираться без web-интерфейса.
 *
 * @author dima
 */
public class WebHooks {

    /** Запрос «синхронизировать сейчас» (сбрасывается SyncFiles). */
    private static final AtomicBoolean SYNC_NOW = new AtomicBoolean(false);

    private WebHooks() {
    }

    /** Отмечает запрос внеочередного цикла (кнопка «Синхронизировать сейчас»). */
    public static void requestSyncNow() {
        SYNC_NOW.set(true);
    }

    /** true, если запрошен внеочередной цикл; сбрасывает флаг. */
    public static boolean consumeSyncNow() {
        return SYNC_NOW.getAndSet(false);
    }
}
