/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.util.HashMap;


/**
 *
 * @author dima
 */
public class ClassConstants {
    private static boolean status;
    private static long runs_sync_time;
    private static long sync_sync_time;
    private static long setup_sync_time;
    private static HashMap Machine;
    private static HashMap Options;
    private static HashMap server;
    private static String ID;
    private static long LastStatusTrueTime=0;

    /**
     * Блокировка «один цикл данного типа за раз» с токеном владельца.
     *
     * Раньше все три цикла (файлы, файлы установки, Run-файлы) делили один
     * общий флаг ClassConstants.status: зависший или долгий цикл установки
     * занимал его навсегда, и файловый цикл каждые 20 секунд молча
     * пропускался («Цикл пропущен: предыдущий цикл не освободил
     * блокировку»). Теперь у каждого типа цикла свой лок. Токен владельца
     * не даёт «зависшему» потоку освободить лок, сброшенный принудительно,
     * а удержание дольше таймаута считается зависанием и сбрасывается:
     * цикл будет запущен заново следующим срабатыванием таймера.
     */
    public static class CycleLock {
        private final String name;
        private boolean held = false;
        private long owner = 0;
        private long takenMs = 0;

        public CycleLock(String name) {
            this.name = name;
        }

        /**
         * Пытается взять лок. Если лок удерживается дольше таймаута
         * (10 минут; переопределяется свойством javasync.stuck.lock.ms
         * для тестов) — считается, что цикл завис, и лок сбрасывается.
         */
        public synchronized boolean tryLock(long owner) {
            if (held) {
                long heldMs = System.currentTimeMillis() - takenMs;
                if (heldMs < stuckTimeoutMs()) {
                    return false;
                }
                System.err.println("[CycleLock:" + name + "] cycle holds the lock "
                        + (heldMs / 60000) + " min without result (stuck?) - force reset");
                web.WebServer.STATUS.log("ERROR", "Цикл «" + name + "» держит блокировку "
                        + (heldMs / 1000) + " с без результата (завис?) — блокировка сброшена принудительно",
                        "Cycle '" + name + "' holds the lock "
                        + (heldMs / 1000) + " s without result (stuck?) - lock force reset");
            }
            held = true;
            this.owner = owner;
            takenMs = System.currentTimeMillis();
            return true;
        }

        /** Освобождает лок; чужой (перехваченный после сброса) не трогает. */
        public synchronized void unlock(long owner) {
            if (held && this.owner == owner) {
                held = false;
                this.owner = 0;
            }
        }

        /** Для диагностики пропусков: как долго удерживается. */
        public synchronized String describe() {
            if (!held) {
                return "блокировка свободна";
            }
            return "предыдущий цикл выполняется " + ((System.currentTimeMillis() - takenMs) / 1000) + " с";
        }

        /** describe() на английском — для консольного лога. */
        public synchronized String describeEn() {
            if (!held) {
                return "lock is free";
            }
            return "previous cycle still running for " + ((System.currentTimeMillis() - takenMs) / 1000) + " s";
        }

        private static long stuckTimeoutMs() {
            long v = 600000L; // 10 минут: обычный цикл укладывается в таймауты ServletCom (15+180 с)
            String p = System.getProperty("javasync.stuck.lock.ms");
            if (p != null) {
                try {
                    v = Long.parseLong(p.trim());
                } catch (NumberFormatException ignore) {
                    // оставляем значение по умолчанию
                }
            }
            return v;
        }
    }

    /** Локи циклов: у каждого типа свой — долгий/зависший цикл установок
     *  больше не блокирует файловый цикл и наоборот. */
    public static final CycleLock FILES_LOCK = new CycleLock("файлов");
    public static final CycleLock SETUP_LOCK = new CycleLock("файлов установки");
    public static final CycleLock RUNS_LOCK = new CycleLock("Run-файлов");

    private static long ownerSeq = 0;

    /** Токен владельца для CycleLock.tryLock/unlock. */
    public static synchronized long nextLockOwner() {
        ownerSeq++;
        return ownerSeq;
    }

    public static void setStatus(boolean temp){
        if (temp){
        LastStatusTrueTime=getDate();
        }
        status=temp;
    }
    public static long getLastStatusTime(){
        return LastStatusTrueTime;
  
    }
    public static boolean getStatus(){
       return status;
    }
    public static void set_Runs_Sync(){
      runs_sync_time=getDate();  
    }
    public static void set_Setup_Sync(){
      setup_sync_time=getDate();  
    }
    public static void set_Sync_Sync(){
      sync_sync_time=getDate();  
    }
    public static long get_Runs_Sync(){
        return runs_sync_time;
    }
    public static long get_Setup_Sync(){
        return setup_sync_time;
    }
      public static long get_Sync_Sync(){
        return sync_sync_time;
    }
      public static void set_Machine(HashMap machine){
          Machine=machine;
      }
      public static HashMap get_Machine(){
          return Machine;
      }
      public static void set_Options(HashMap options){
          Options=options;
      }
      public static HashMap get_Options(){
          return Options;
      }
      public static void set_server(HashMap Server){
          server=Server;
      }
      public static HashMap get_Server(){
          return server;
      }
      public static void set_ID(String id){
          ID=id;
      }
      public static String get_ID(){
          return ID;
      }
     private static long getDate(){
     return System.currentTimeMillis();
      
  }
}
