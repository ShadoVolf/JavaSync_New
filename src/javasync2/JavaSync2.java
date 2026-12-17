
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
      TimingLog("Конфигурация загружена");
   if (!Config.get("Serial#").toString().contains("###")){   // Проверяем установлен ли серийный номер в конфигурационом файле
      Connection.TestServers(Config);
      Connection.printServersTable();
      //Лог подключения к серверу синхронизации для web-интерфейса (страница «Сервер»)
      {
          ArrayList serversList = OptionsSync.getServerList();
          int onlineCount = 0;
          if (serversList != null) {
              for (Object row : serversList) {
                  if (row instanceof HashMap sr) {
                      String onl = String.valueOf(sr.get("Online"));
                      if ("true".equals(onl) || "1".equals(onl)) {
                          onlineCount++;
                      }
                  }
              }
          }
          web.WebServer.STATUS.log("SERVER", "Список серверов приложений получен: "
                  + (serversList == null ? 0 : serversList.size()) + " шт., онлайн: " + onlineCount);
      }
        ClassConstants.setStatus(true);
        TimingLog("Список серверов получен и проверен");
      //*****************************************************************************************
      //**Работа************************************
        //HashMap server=OptionsSync.getServer();
       //тестовый сервер
       HashMap server=OptionsSync.getLocalServer();

       ServerIP=server.get("IP").toString();
       ServerPort=Integer.valueOf(server.get("Port").toString());
       web.WebServer.STATUS.serverIP = ServerIP;
       web.WebServer.STATUS.serverPort = ServerPort;
       web.WebServer.STATUS.log("SERVER", "Выбран сервер синхронизации " + ServerIP + ":" + ServerPort);
       if (utyl.isXP()){
         System.out.println("Connection....   "+ServerIP+"  PORT:"+ ServerPort);
       }
       else {
         System.out.println("\u001B[32m"+"Connection....  \u001B[34mIP "+ServerIP+"  PORT:"+ ServerPort);
       }
        
       utyl u = new utyl();
        ID=u.getID();
        TimingLog("ID программы получен "+ID);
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
        TimingLog("Проверка локального файла опций завершена");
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
        TimingLog("Опции программы загружены (AutoUpdate=" + (AutoUpdateEnabled ? "1" : "0") + ")");
        // Один лог при старте (async) — дублирующие SendLOG/SendError убраны,
        // чтобы не плодить 4× ~21 с запросов к медленным Log/Error servlet'ам
        u.SendLOG("Запуск программы синхронизации ID "+ID+" Серийный номер установки "+Serial
                +" Текущий IP адрес "+utyl.getIPLocal()
                +" AutoUpdate="+(AutoUpdateEnabled ? "1" : "0"));
        if (AutoUpdateEnabled){
        if(utyl.isXP()){
            System.out.println("Update...");
        }
        else {
          System.out.println("\u001B[32mUpdate...");  
        }
        TimingLog("Запущена проверка обновлений");
        try {
        Update up_1 = new Update(ID, "HTTP",ServerIP,ServerPort); 
        ArrayList update_list =up_1.getFilesList(utyl.getIPLocal());//Получаем список файлов для обновления
        TimingLog("getFilesList завершён");
        update_list = up_1.getFilesINF(update_list);
        TimingLog("getFilesINF завершён");
        utyl.printTableUpdateFilesList(update_list);
        ArrayList files = up_1.getFilesUpdated(update_list, utyl.getIPLocal());
        TimingLog("getFilesUpdated завершён");
        ArrayList out =up_1.SaveUpdatedFiles(files);
        TimingLog("SaveUpdatedFiles завершён");
       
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
        TimingLog("Проверка обновлений завершена");
        }
        else {
            //Автообновление отключено - удаляем старый файл обновления если есть
            System.out.println("Auto update disabled by option AutoUpdate=0");
            File rf_old=  new File("Update.info");
            if (rf_old.exists()){
                rf_old.delete();
            }
            TimingLog("Проверка обновлений пропущена (AutoUpdate=0)");
        }

        if(utyl.isXP()){
            System.out.println("Sync ID "+ID+" Serial  "+Serial+" IP "+utyl.getIPLocal());
        }
        else {
          System.out.println("\u001B[32m"+"Sync ID "+ID+" Serial  "+Serial+" IP "+utyl.getIPLocal());  
        }
        
        
        TimingLog("Перед LoadOptions (OptionsPro)");
        OptionsPro=u.LoadOptions(ID);
        TimingLog("После LoadOptions (OptionsPro)");
        if (OptionsPro!=null){
         //Обновляем локальный JSON файл настроек регистрации
         LocalRegSettings.save(ID, Serial, utyl.getIPLocal(), "JavaSync2", OptionsPro);
         utyl.printTableOptions(OptionsPro);//Печатаем таблицу настроек**************************************************************************
   
         if (!u.getMachineType(ID).equals("8")){
             if(OptionsPro.get("RunsFilesSyncronization").toString().equals("1")){
                     Timer Run_S = new Timer();
                     Runs_Sync r = new Runs_Sync(ID,ServerIP,ServerPort);
                     Run_S.schedule(r, 15000,Integer.valueOf(OptionsPro.get("Time").toString())*1000*10);
             }
             else {
                     // System.out.println("Run files syncronization not run");   
             }
         }
         else{
             System.out.println("Run files syncronization not run");
         }
         if(OptionsPro.get("SetupFilesSyncronization").toString().equals("1")){
         Timer Run_Sync_Setup= new Timer();
         syncSetupFiles syncSetup= new syncSetupFiles(ID,ServerIP,ServerPort);
         Run_Sync_Setup.schedule(syncSetup, 30000,Integer.valueOf(OptionsPro.get("Time").toString())*1000*5);
         }
         else {
           //System.out.println("Setup files syncronization not run");  
         }
        }
        System.out.println();
        System.out.print("\u001B[32mSynchronization started.....");
        Timer timer = new Timer();
        SyncFiles sync = new SyncFiles(ID,ServerIP,ServerPort);
        timer.schedule(sync, 5000, Integer.valueOf(OptionsPro.get("Time").toString())*1000);
        TimingLog("Таймеры синхронизации запущены, первый поиск файлов через 5000 ms"); 

        //Web-интерфейс: состояние клиента для страниц Обзор/Файлы/Конфигурация/Журнал
        web.WebServer.STATUS.id = ID;
        web.WebServer.STATUS.serial = Serial;
        web.WebServer.STATUS.ip = utyl.getIPLocal();
        web.WebServer.STATUS.serverIP = ServerIP;
        web.WebServer.STATUS.serverPort = ServerPort;
        web.WebServer.STATUS.version = web.WebUtil.appVersion();
        web.WebServer.start();
        web.WebServer.STATUS.log("INFO", "Клиент синхронизации запущен, web-интерфейс "
                + (web.WebServer.started ? "активен" : "отключён (WebEnabled != 1 в Sync.config)"));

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
