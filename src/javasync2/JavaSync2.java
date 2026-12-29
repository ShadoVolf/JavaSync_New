
/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;


import ConfigUtils.Config_Template;
import java.util.HashMap;
import java.util.Timer;
import ConfigUtils.ReadConfig;
import ConfigUtils.WriteConfig;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import updateutils.Update;



/**
 *
 * @author dima
 */
public class JavaSync2 {

    /** Время старта программы для расчета таймингов операций загрузки */
    public static long ProgramStartMs = System.currentTimeMillis();

    /**
     * Выводит в консоль этап загрузки с накопительным временем от старта программы
     * @param Stage название этапа
     */
    /**
     * Включение/отключение таймингов: параметр Timing_ON (1/0).
     * По умолчанию выключено — ничего не печатаем, пока явно не включили
     * из локального JSON или опций с сервера.
     */
    public static boolean TimingEnabled = false;

    /**
     * Применяет флаг Timing_ON из карты опций (1 = вкл, 0 / нет ключа = выкл).
     * Вызывать сразу после загрузки опций, до любых TimingLog.
     */
    public static void applyTimingFromOptions(HashMap options) {
        if (options != null && options.containsKey("Timing_ON")) {
            TimingEnabled = !options.get("Timing_ON").toString().trim().equals("0");
        } else {
            TimingEnabled = false;
        }
    }

    /**
     * Выводит в консоль этап загрузки с накопительным временем от старта программы
     * если тайминги включены параметром Timing_ON
     * @param Stage название этапа
     */
    public static void TimingLog(String Stage){
        if (!TimingEnabled){
            return;
        }
        System.out.println("[TIMING] +" + (System.currentTimeMillis() - ProgramStartMs) + " ms - " + Stage);
    }

    /**
     * @param args the command line arguments
     */
  private static String ServerIP="";
  private static int ServerPort=0;
  private static String ID;
  private static String Serial;
  private static HashMap OptionsPro;
  private static LinkedHashMap Config;
  private static HashMap StatusID;
  
    public static void main(String[] args) {

    //До любого AWT-вызова: лечение «полуустановленного» Java Access Bridge
    //(AWTError «Assistive Technology not found» ломает первый снимок экрана
    //в цикле скриншотов W2200). Должно выполняться до загрузки любого
    //AWT-класса/тулкита, поэтому — первой строкой main.
        javasync2.W2200ScreenAnalyzer.prepareAwt();

    //Включение/отключение таймингов: начальное значение из локального JSON,
    //после загрузки опций из БД значение уточняется (параметр Timing_ON 1/0)
        applyTimingFromOptions(LocalRegSettings.getOptions());

    //Загрузка файла конфигурации
        String  ConfigName=WriteConfig.GetFullPath("Sync", "");
        File f1= new File(ConfigName); 
//Проверяем наличие файла если его нет создаем из шаблона     
        if (!f1.exists()){
         WriteConfig wr =new WriteConfig(ConfigName);
         wr.CreateFromTemplate(Config_Template.getTemplate("Sync2"));
        }
//Проверяем соответсвие файла шаблону
        else {
            if (!ReadConfig.TestConfig("Sync2", "Sync", "")){
               f1.delete();
                WriteConfig wr =new WriteConfig(ConfigName);
                wr.CreateFromTemplate(Config_Template.getTemplate("Sync2"));
            }
        }
//Читаем файл конфигурации     
      try {
          Config=ReadConfig.Read("Sync", "");
          OptionsSync.setConfig(Config);
      } catch (IOException ex) {
          Logger.getLogger(JavaSync2.class.getName()).log(Level.SEVERE, null, ex);
      }
      TimingLog("Configuration loaded");
   if (!Config.get("Serial#").toString().contains("###")){   // Проверяем установлен ли серийный номер в конфигурационом файле
      Connection.TestServers(Config);
      Connection.printServersTable();
        ClassConstants.setStatus(true);
        TimingLog("Server list received and checked");
      //*****************************************************************************************
      //**Работа************************************
       //Сервер по режиму из ServerSettings.json: auto (по умолчанию, алгоритм
       //утилиты соединения), local (тестовый, ID=1) или manual (выбранный из
       //доступных). Недоступный сервер режима заменяется автоматическим выбором.
       HashMap server=ServerSelect.apply();
       //сервер может появиться позже запуска программы (медленный старт
       //сети после включения установки): несколько попыток выбора перед
       //выходом — раньше программа завершалась сразу и синхронизация
       //не запускалась до ручного повторного запуска
       for (int bootAttempt = 2; bootAttempt <= 4 && server==null; bootAttempt++){
           System.out.println("No application servers available (attempt "
                   + (bootAttempt - 1) + " of 4), retry in 15 s...");
           try {
               Thread.sleep(15000L);
           } catch (InterruptedException ie) {
               Thread.currentThread().interrupt();
               break;
           }
           server=ServerSelect.apply();
       }
       if (server==null){
         System.out.print(Color.RED);
         System.out.print("No application servers available - check Sync.config (Application_Server_Main/Reserv)");
         System.out.print(Color.RESET);
         System.exit(1);
       }

       ServerIP=server.get("IP").toString();
       ServerPort=Integer.valueOf(server.get("Port").toString());
       if (utyl.isXP()){
         System.out.println("Connection....   "+ServerIP+"  PORT:"+ ServerPort);   
       }
       else {
         System.out.println("\u001B[32m"+"Connection....  \u001B[34mIP "+ServerIP+"  PORT:"+ ServerPort);  
       }
        
       utyl u = new utyl();
        ID=u.getID();
        TimingLog("Program ID received "+ID);
        //**Проверяем наличие файла с настройками
        File Op_file = new File("RegPaths.info");
        
        if (Op_file.exists() & OptionsSync.getStatusID().equals("Work")){
            ArrayList op = new ArrayList();
            op = CSV.readOptions("RegPaths.info");
            if (u.UpdateOptions(ID, op)){
               u.SendError("Опции программы обновлены из локального файла "+ID+" Серийный номер установки  "+Serial+" Текущий IP адрес "+utyl.getIPLocal()); 
               System.out.println("Options succefuly updated please restart program...");
               //Сохраняем обновленные опции дополнительно в локальный JSON файл
               HashMap jsonOptions = new HashMap();
               for (Object row : op){
                   HashMap rowH = (HashMap)row;
                   jsonOptions.put(rowH.get("Parametr").toString(), rowH.get("Value"));
               }
               LocalRegSettings.save(ID, OptionsSync.getConfig().get("Serial#").toString(), utyl.getIPLocal(), "JavaSync2", jsonOptions);
               Op_file.delete();
               System.exit(0);
               
            }
            
        }
        TimingLog("Local options file check done");
        Serial=OptionsSync.getConfig().get("Serial#").toString();
       //Загружаем опции программы один раз: по ним определяются AutoUpdate и Timing_ON
        HashMap PreOptions = u.LoadOptions(ID);
        if (PreOptions == null){
            //Сервер недоступен - используем локальные настройки из JSON
            PreOptions = ClassConstants.get_Options();
        }
        // Сразу применяем Timing_ON из загруженных опций — до любых TimingLog
        applyTimingFromOptions(PreOptions);
        boolean AutoUpdateEnabled = true;
        if (PreOptions != null && PreOptions.containsKey("AutoUpdate")){
            if (PreOptions.get("AutoUpdate").toString().trim().equals("0")){
                AutoUpdateEnabled = false;
            }
        }
        TimingLog("Program options loaded (AutoUpdate=" + (AutoUpdateEnabled ? "1" : "0") + ")");
        // Один лог при старте (async) — дублирующие SendLOG/SendError убраны,
        // чтобы не плодить 4× ~21 с запросов к медленным Log/Error servlet'ам
        u.SendLOG("Запуск программы синхронизации ID "+ID+" Серийный номер установки "+Serial
                +" Текущий IP адрес "+utyl.getIPLocal()
                +" AutoUpdate="+(AutoUpdateEnabled ? "1" : "0"));
        if (AutoUpdateEnabled && ID!=null && ID.trim().length()>0){
        //Проверка обновления — только с валидным ID: без регистрации сервер
        //возвращает пустой ответ, а updateutils.Update.getFilesList падал
        //NPE на temp.get("List") (null-карта) — «Update check skipped:
        //NullPointerException: null» из лога установки. После регистрации
        //(getID) ID всегда непустой; сторож автостарта запустит циклы,
        //когда регистрация пройдёт.
        if(utyl.isXP()){
            System.out.println("Update...");
        }
        else {
          System.out.println("\u001B[32mUpdate...");  
        }
        TimingLog("Update check started");
        try {
        Update up_1 = new Update(ID, "HTTP",ServerIP,ServerPort); 
        ArrayList update_list =up_1.getFilesList(utyl.getIPLocal());//Получаем список файлов для обновления
        TimingLog("getFilesList done");
        update_list = up_1.getFilesINF(update_list);
        TimingLog("getFilesINF done");
        utyl.printTableUpdateFilesList(update_list);
        ArrayList files = up_1.getFilesUpdated(update_list, utyl.getIPLocal());
        TimingLog("getFilesUpdated done");
        ArrayList out =up_1.SaveUpdatedFiles(files);
        TimingLog("SaveUpdatedFiles done");
       
        if (out.size()>0){
          CSV.write(out, "Update.info");  
  
        System.err.println("Program out of date. Please restart...");
        //System.exit(0);
       
        }
        else {
            File rf=  new File("Update.info");   //Если обновлений не найдено удаляем файл
            if (rf.exists()){
                rf.delete();
            }
        }
        }
        catch (Exception ex) {
           //Сервер недоступен - проверка обновления пропущена, работаем с локальными настройками
           System.err.println("Update check skipped: "+ex.getClass().getSimpleName()+": "+ex.getMessage());
        }
        TimingLog("Update check done");
        }
        else {
            //Автообновление отключено - удаляем старый файл обновления если есть
            System.out.println("Auto update disabled by option AutoUpdate=0");
            File rf_old=  new File("Update.info");
            if (rf_old.exists()){
                rf_old.delete();
            }
            TimingLog("Update check skipped (AutoUpdate=0)");
        }

        if(utyl.isXP()){
            System.out.println("Sync ID "+ID+" Serial  "+Serial+" IP "+utyl.getIPLocal());
        }
        else {
          System.out.println("\u001B[32m"+"Sync ID "+ID+" Serial  "+Serial+" IP "+utyl.getIPLocal());  
        }
        
        
        TimingLog("Before LoadOptions (OptionsPro)");
        OptionsPro=u.LoadOptions(ID);
        TimingLog("After LoadOptions (OptionsPro)");
        if (OptionsPro!=null){
         //Обновляем локальный JSON файл настроек регистрации
         LocalRegSettings.save(ID, Serial, utyl.getIPLocal(), "JavaSync2", OptionsPro);
         utyl.printTableOptions(OptionsPro);//Печатаем таблицу настроек**************************************************************************
         //Тип настроек, которые загружаем: код набора файлов установки
         //Setup_M_Type — выводим в консоль и журнал web (виден и на странице
         //«Обзор»): сразу видно, КАКОЙ набор файлов сравнивается и скачивается
         u.printSetupType(ID);
         TimingLog("Setup_M_Type resolved");
         //Каталоги из опций создаются при отсутствии (в т.ч. шаблонные пути
         //новой регистрации): отсутствующий каталог — не ошибка, циклы
         //должны работать сразу, сохранение файлов создаёт вложенные пути
         utyl.ensureOptionDirectories(OptionsPro);
         TimingLog("Option directories ensured");
        }
        System.out.println();
        System.out.print("\u001B[32mSynchronization started.....");
        //Циклы синхронизации запускаются через SyncController: им же управляет
        //web-интерфейс (перезапуск с новыми настройками без перезапуска программы)
        String syncResult = SyncController.start();
        //сторож автостарта: если при старте сервер/ID были недоступны и
        //циклы не запустились — запустит их, как только сервер появится;
        //перезапустит циклы при смене активного сервера (таймеры держат
        //адрес на момент создания)
        SyncController.startAutoWatchdog();
        TimingLog("Sync timers started: " + SyncController.lastResultEn());

        //Web-интерфейс: состояние клиента для страниц /, /files, /config, /log
        web.WebServer.STATUS.id = ID;
        web.WebServer.STATUS.serial = Serial;
        web.WebServer.STATUS.ip = utyl.getIPLocal();
        web.WebServer.STATUS.serverIP = ServerIP;
        web.WebServer.STATUS.serverPort = ServerPort;
        web.WebServer.STATUS.version = web.WebServer.appVersion();
        web.WebServer.start();
        web.WebServer.STATUS.log("INFO", "Клиент синхронизации запущен, web-интерфейс "
                + (web.WebServer.started ? "активен" : "отключён (WebEnabled != 1 в Sync.config)"),
                "Sync client started, web UI "
                + (web.WebServer.started ? "active" : "disabled (WebEnabled != 1 in Sync.config)"));

        //Событие состояния установки: Старт (журнал installation_state_log
        //на сервере; таблица создаётся автоматически). В сообщении - причина
        //запуска (автостарт/web-интерфейс) и версия клиента.
        try {
            String startMessage = "Запуск программы синхронизации (автостарт"
                    + (syncResult != null ? ", результат: " + syncResult : "")
                    + "), версия " + web.WebServer.appVersion();
            new utyl().SendStateEvent("Start", startMessage);
        } catch (Throwable t) {
            System.err.println("SendStateEvent Start: " + t);
        }

        //Стоп при завершении JVM (Ctrl+C, закрытие окна консоли, logout):
        //daemon-поток не помешает быстрому выходу; событие уходит на сервер
        //fire-and-forget, отправка не блокирует завершение.
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            public void run() {
                try {
                    String stopMessage = "Остановка программы синхронизации (завершение JVM)";
                    new utyl().SendStateEvent("Stop", stopMessage);
                    // daemon-потоку нужно время дойти до сервера
                    try { Thread.sleep(1500L); } catch (InterruptedException ignore) {}
                } catch (Throwable t) {
                    // завершение не должно падать
                }
            }
        }, "state-stop-hook"));

       /* Timer a_timer = new Timer();
        AccidentTimer ac = new AccidentTimer();
        a_timer.scheduleAtFixedRate(ac, 60*1000, 5*60*1000);
       */ 
    }
   else {
     System.out.print(Color.RED);
     System.out.print("Equipmenr serial # not set, change config file");
     System.out.print(Color.RESET);
   }
  }

    
}
