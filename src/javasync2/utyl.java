/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import Servers.Apps.Send;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.Tlhelp32;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT;
import java.util.Iterator;
import java.util.Map;



/**
 *
 * @author dima
 */
public class utyl {
    private  String ServerIP;
    private  int ServerPort;
    public utyl (){
        ServerIP = OptionsSync.getServer().get("IP").toString();
        ServerPort = Integer.parseInt(OptionsSync.getServer().get("Port").toString());
        if (Connection.ConnectToApps(ServerIP, ServerPort)){
             //текущий сервер не отвечает: ищем живой; если мертвы все — ждём
             if(Connection.TestServers()){
                ProgramWait(5);
             }
             else{
                ChangeServer();
             }
        }
        else{
            //текущий сервер отвечает — НЕ гонимся за «самым быстрым»:
            //раньше в режиме auto каждый цикл перепроверял AccessTime и
            //переключал MES1<->MES2, засоряя журнал «Изменен сервер
            //синхрогнизации» и меняя сервер во время процесса синхронизации.
            //Смена сервера теперь только при реальном отказе текущего.
        }

    }
/**
 * Изменеяет текущий сервер синхронизации и заново загружает опции синхронихзации
 */    
private void ChangeServer(){
    System.out.println();
    System.out.print(Color.GREEN_BOLD);
    System.out.print("Change active server");
    System.out.print(Color.RESET);
    Connection.printServersTable();
    ServerIP = OptionsSync.getServer().get("IP").toString();
    ServerPort = Integer.parseInt(OptionsSync.getServer().get("Port").toString());
    System.out.println("\u001B[32m"+"Connection....  \u001B[34mIP "+ServerIP+"  PORT:"+ ServerPort);
    utyl.printTableOptions(ForceLoadOptions(getID()));
    //в сокращённом журнале смена сервера не пишется в лог сервера:
    //сообщение появлялось при каждом переключении и засоряло Sync_LOG;
    //в полном журнале остаётся как средство диагностики
    if (web.WebServer.STATUS.isFullLog()){
        SendLOG("Изменен сервер синхронизации на IP " + ServerIP+"  PORT:"+ ServerPort);
    }

}
   /**
    * Возвращает список открытых окон через user32
    * @return 
    */ 
   public static List<String> getAllWindowNames() {
        final List<String> windowNames = new ArrayList<String>();
        final User32 user32 = User32.INSTANCE;
        
        user32.EnumWindows(new WinUser.WNDENUMPROC() {
            public boolean callback(WinDef.HWND hwnd, Pointer pointer) {
                char[] windowText = new char[512];
                user32.GetWindowText(hwnd, windowText, 512);
                String wText = Native.toString(windowText);
                if(!wText.isEmpty()) {
                    windowNames.add(wText);
                }
                return true;
            }
        }, Pointer.NULL);
        
        return windowNames;
    }
  /**
   * Проверяет в списке открытых окон окно содержащие в заголовке параметр
   * @param processName
   * @return 
   */
    public static boolean PrintWindowsNames(String processName) {
        boolean result = false;
        List<String> windowNames = getAllWindowNames();
        for(String name : windowNames) {
            if (name.contains(processName)){
                result = true;
            }
        }
        return result;
   }  
   /**
    * Выводит список активных приложений USer32
    * @return 
    */
     public static List<String> getRunningApplications() {
        List<String> runningApps = new ArrayList<String>();

        WinNT.HANDLE snapshot = Kernel32.INSTANCE.CreateToolhelp32Snapshot(Tlhelp32.TH32CS_SNAPPROCESS, new WinDef.DWORD(0));
        Tlhelp32.PROCESSENTRY32.ByReference pe32 = new Tlhelp32.PROCESSENTRY32.ByReference();
        while (Kernel32.INSTANCE.Process32Next(snapshot, pe32)) {
            String appName = Native.toString(pe32.szExeFile);
            runningApps.add(appName);
        }

        Kernel32.INSTANCE.CloseHandle(snapshot);

        return runningApps;
    }

    
    
  /**
     *
     * @return Возвращает текущую дату и время в формате dd.MM.yy hh:mm:ss
     */
    public static String getDateTimeString(){
         Date date = new Date();
    SimpleDateFormat formatForDateNow = new SimpleDateFormat("dd.MM.yy hh:mm:ss");
    String result=formatForDateNow.format(date);
    return result;
    }   
    /**
     *
     * @return Возвращает текущую дату и время в формате dd.MM.yy hh:mm:ss
     */
    /**
     * @return Возвращает текущую дату и время в сортируемом формате yyyy-MM-dd HH:mm:ss
     */
    public static String getDateTimeSortableString(){
         Date date = new Date();
    SimpleDateFormat formatForDateNow = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    String result=formatForDateNow.format(date);
    return result;
    }   
    public static String getDateMonthString(){
         Date date = new Date();
    SimpleDateFormat formatForDateNow = new SimpleDateFormat("MM.yy");
    String result=formatForDateNow.format(date);
    return result;
    }  
    /**
     * Вовращает дату и время для использование в названии файла
     * @return 
     */
     public static String getFileDate(){
         Date date = new Date();
    SimpleDateFormat formatForDateNow = new SimpleDateFormat("yy_MM_dd_HHmmss");
    String result=formatForDateNow.format(date);
    return result;
    } 
    
  /**
   * Проверяет запущен ли процесс с этим именем в среде windows/
   * @param processName имя процесса
   * @return 
   */
 public static boolean isProcessRunning(String processName) {
       boolean result=false;
     try {
            String tasksCmd = System.getenv("windir") +"/system32/tasklist.exe /V /fi \"STATUS eq running\"";
            Process p = Runtime.getRuntime().exec(tasksCmd);
            BufferedReader input = new BufferedReader(new InputStreamReader(p.getInputStream()));
            ArrayList<String> procs = new ArrayList<String>();
            String line;
            while ((line = input.readLine()) != null) {
                procs.add(line);
            }
            input.close();
            for (String row:procs){
                System.out.println(row);
                if (row.contains(processName)){
                   result = true; 
                   break;
                }
            }
  
        } catch (IOException ex) {
            Logger.getLogger(utyl.class.getName()).log(Level.SEVERE, null, ex);
        }
     return result;
    }

 /**
  * Возвращает значение локального IP адреса компьютера
  * @return 
  */
  public static String getIPLocal(){
 InetAddress in = null;
 InetAddress in192 = null;
        try {

            Enumeration e = NetworkInterface.getNetworkInterfaces();
            while(e.hasMoreElements())
            {
                NetworkInterface n = (NetworkInterface) e.nextElement();
                Enumeration ee = n.getInetAddresses();
                while (ee.hasMoreElements())
                {
                    InetAddress i = (InetAddress) ee.nextElement();
                    String tr = i.getHostAddress();
                    if (tr.contains("172")){
                        in=i;
                    }
                    if (tr.contains("192")){
                        in192=i;
                    }
                }
            }
            
        } catch (SocketException ex) {
            Logger.getLogger(utyl.class.getName()).log(Level.SEVERE, null, ex);
            
        }
        if (in==null & in192!=null){
            in=in192;
        }
        if (in==null){
            //Нет адресов 172.*/192.* (например, Linux/CI-среда) — не падаем,
            //возвращаем адрес localhost или 127.0.0.1
            try {
                return InetAddress.getLocalHost().getHostAddress();
            } catch (Exception ex) {
                return "127.0.0.1";
            }
        }
        return in.getHostAddress();
    }

  /**
   * Возвращает True если OS Windows XP
   * @return 
   */
  public static boolean isXP(){
      String osName = System.getProperty("os.name");
         boolean Xp = false;
         if (osName.contains("XP")){
             Xp = true;
         }
         return Xp;
  }
 /**
  * Ожидает появления любого активного сервера из списка доступных и подключается к нему
  * @param Time -  время ожидания в минутах
  * @return  Error =  true  если сервер не найден
  */
  private boolean ProgramWait(int Time){
      boolean result=false;
      SendError("Не найден активный сервер приложений программа переведена в режим ожидания ID "+getID());
      System.out.println();
      int count=0;
      System.out.print(Color.RED_BACKGROUND);
      System.out.print("Waiting for active server... "+String.valueOf(count*5)+" min");
      System.out.print(Color.RESET);
        try {
                //ограниченное ожидание: раньше цикл ждал бесконечно, всё это
                //время держа блокировку своего типа; после лимита цикл
                //прерывается и повторится при следующем срабатывании таймера
                while (!result && count < 6){
                  result=Connection.TestServers();
                  if (result) {
                      break;
                  }
                  Thread.sleep(Time*60*1000);
                  count++;
                  System.out.print(Color.RED_BACKGROUND);
                  System.out.print("/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b");
                  System.out.print("Waiting for active server... "+String.valueOf(count*5)+" min");
                  System.out.print(Color.RESET);
                }
              } catch (InterruptedException ex) {
                SendError("Ошибка приостановки работы приложения");
              }
      if (!result){
          SendError("Активный сервер приложений не найден за "+String.valueOf(count*Time)
                  +" мин ожидания — цикл прерван, повтор при следующем запуске таймера ID "+getID());
      }
     return result;
  }
  
  public String getID(){
      //ID не меняется во время работы программы - используем кэш, чтобы
      //не выполнять сетевой запрос getProgramID при каждом SendError/SendLOG
      String CachedID=ClassConstants.get_ID();
      if (CachedID!=null && CachedID.length()>0){
          return CachedID;
      }
       String ID = "";
       String Serial=OptionsSync.getConfig().get("Serial#").toString();
        HashMap temp = new HashMap();
       temp.put("IP", getIPLocal());
       temp.put("Type", "JavaSync2");
       temp.put("Serial", Serial);
      //Запрос ID программы на сервер: /Main/getProgramID с серийным
      //номером установки и её IP-адресом (не 127.0.0.1)
      System.out.println("[getID] Program ID request: server " + ServerIP + ":" + ServerPort
              + " (/Main/getProgramID), serial " + Serial + ", IP " + getIPLocal());
      web.WebServer.STATUS.log("INFO", "Запрос ID программы: сервер " + ServerIP + ":" + ServerPort
              + " (getProgramID), серийный номер " + Serial + ", IP " + getIPLocal(),
              "Program ID request: server " + ServerIP + ":" + ServerPort
              + " (getProgramID), serial " + Serial + ", IP " + getIPLocal());
      long t0 = System.currentTimeMillis();
      Object te = Send.Data(temp,"getProgramID", ServerIP, ServerPort);
      long dt = System.currentTimeMillis() - t0;
      JavaSync2.TimingLog("getProgramID (" + dt + " ms) → " + (te != null ? te.toString() : "null"));
      //Пустой ответ сервера = IP+Serial НЕ ЗАРЕГИСТРИРОВАНЫ (новая установка
      //или смена IP): сервер Main на getProgramID незарегистрированного
      //адреса отвечает ПУСТОЙ СТРОКОЙ (фикс сервера: раньше при сбое БД
      //соединение закрывалось без ответа — «Unexpected end of file»).
      //Проверка «te != null» пропускала пустую строку как валидный ID:
      //статус Work без регистрации, пустая таблица опций, NPE проверки
      //обновления, вечный «Client is not registered» у сторожа автостарта.
      boolean serverAnswered = (te != null);
      if (serverAnswered && te.toString().trim().length() > 0)
        {
          ID=te.toString().trim();
          System.out.println("[getID] Server returned program ID " + ID);
          web.WebServer.STATUS.log("INFO", "ID программы получен от сервера: " + ID
                  + " (серийный номер " + Serial + ", IP " + getIPLocal() + ")",
                  "Program ID received from server: " + ID
                  + " (serial " + Serial + ", IP " + getIPLocal() + ")");
          OptionsSync.setStatusID("Work");
        }
      else
        {
        //Сервер НЕ ОТВЕТИЛ (null — сеть/зависший сервер) ИЛИ программа с
        //этим IP+Serial не зарегистрирована (сервер ответил ПУСТОЙ строкой —
        //например, после смены IP установки; пустой ID = нет регистрации).
        //Пробуем восстановить из локального файла, затем регистрируемся заново.
        String SavedID=LocalRegSettings.getValue(LocalRegSettings.KEY_ID);
        HashMap SavedOptions=LocalRegSettings.getOptions();
        if (SavedID!=null && SavedID.length()>0 && !serverAnswered){
            //Локальный ID используем ТОЛЬКО когда сервер недоступен: живой
            //сервер, ответивший «не зарегистрирован», авторитетен — смена IP
            //по дизайну системы ведёт к НОВОЙ регистрации (RegProgramID).
            //При этом опции нового ID в БД перезаписываются ЛОКАЛЬНЫМИ
            //настройками установки (см. ниже «ЛОКАЛЬНЫЕ НАСТРОЙКИ ИМЕЮТ
            //ПРИОРИТЕТ НАД ШАБЛОНОМ») — шаблон program_options_type
            //остаётся только для параметров, которых нет в локальном файле.
            //Раньше локальный ID применялся и при пустом ответе сервера:
            //установка со сменённым IP навсегда оставалась со «старым» ID,
            //записи шли в чужую строку Program_Options_ID.
            ID=SavedID;
            if (SavedOptions!=null && SavedOptions.size()>0){
                ClassConstants.set_Options(SavedOptions);
            }
            OptionsSync.setStatusID("Work");
            System.err.println("[getID] Server unavailable. Registration restored from local file "
                    +LocalRegSettings.FILE_NAME+" ID "+ID+" Serial "+Serial+" IP "+getIPLocal());
            web.WebServer.STATUS.log("INFO", "ID программы " + ID + " восстановлен из локального "
                    +LocalRegSettings.FILE_NAME+" (сервер недоступен, серийный номер "+Serial+")",
                    "Program ID " + ID + " restored from local "
                    + LocalRegSettings.FILE_NAME + " (server unavailable, serial " + Serial + ")");
            ClassConstants.set_ID(ID);
            return ID;
        }
         //Локальных настроек нет - выполняем регистрацию на сервере
         //(RegProgramID: серийный номер + IP установки). Регистрация при
         //зависшем сервере не висит: Send.Data завершается по таймауту
         //(Servers.Apps.Connect: 15 с соединение / 120 с чтение).
         temp.put("Serial", Serial);
         System.out.println("[getID] Program not registered - registering on server "
                 + ServerIP + ":" + ServerPort + " (serial " + Serial + ", IP " + getIPLocal() + ")");
         web.WebServer.STATUS.log("INFO", "Регистрация программы на сервере " + ServerIP + ":" + ServerPort
                 + " (RegProgramID): серийный номер " + Serial + ", IP " + getIPLocal(),
                 "Registering program on server " + ServerIP + ":" + ServerPort
                 + " (RegProgramID): serial " + Serial + ", IP " + getIPLocal());
         long tReg = System.currentTimeMillis();
         Object tt=Send.Data(temp,"RegProgramID", ServerIP, ServerPort);
         long dtReg = System.currentTimeMillis() - tReg;
         JavaSync2.TimingLog("RegProgramID (" + dtReg + " ms) → " + (tt != null ? tt.toString() : "null"));
         if (tt!=null && tt.toString().trim().length()>0){
           ID=tt.toString().trim();
           //Кэшируем ID ДО всего остального: ниже SendLOG (журнал о
           //регистрации) сам вызывает getID() — без кэша каждый вызов
           //заново проходил ветку регистрации (бесконечный цикл
           //getProgramID → RegProgramID → LoadOptions → SendLOG → getID…)
           ClassConstants.set_ID(ID);
           System.out.println("[getID] Program registered, ID " + ID);
           web.WebServer.STATUS.log("INFO", "Программа зарегистрирована на сервере, ID " + ID
                   + " (серийный номер " + Serial + ", IP " + getIPLocal() + ")",
                   "Program registered on server, ID " + ID
                   + " (serial " + Serial + ", IP " + getIPLocal() + ")");
         }
         else {
           //Регистрация не удалась (сеть недоступна ИЛИ сервер ответил
           //пустым ID — сбой БД на его стороне: RegProgramID тоже отвечает
           //пустой строкой при сбое). Пробуем локальный файл — установка
           //продолжит работу со старым ID до восстановления сервера;
           //сообщения в БД не отправляем (рекурсия getID -> SendError -> getID).
           if (SavedID!=null && SavedID.length()>0){
               ID=SavedID;
               if (SavedOptions!=null && SavedOptions.size()>0){
                   ClassConstants.set_Options(SavedOptions);
               }
               OptionsSync.setStatusID("Work");
               System.err.println("[getID] Registration failed, ID restored from local file "
                       +LocalRegSettings.FILE_NAME+" ID "+ID+" Serial "+Serial+" IP "+getIPLocal());
               web.WebServer.STATUS.log("INFO", "Регистрация на сервере не удалась, ID программы "
                       + ID + " восстановлен из локального " + LocalRegSettings.FILE_NAME,
                       "Registration failed, program ID " + ID + " restored from local "
                       + LocalRegSettings.FILE_NAME);
               ClassConstants.set_ID(ID);
               return ID;
           }
           System.err.println("[getID] Registration error on server "+ServerIP+":"+ServerPort
                   +" IP "+getIPLocal()+" Serial "+Serial+". Local settings file "
                   +LocalRegSettings.FILE_NAME+" not found");
           ClassConstants.set_ID("");
           return "";
         }
           try {
               //Пауза перед загрузкой опций новой регистрации: раньше
               //безусловные 5 с держали старт; теперь короткая (1 с) -
               //серверу нужно завершить вставку строки регистрации и
               //опций (createProgramOptions), 1 с достаточно, а таймауты
               //Send.Data гарантируют завершение при зависшем сервере
               Thread.sleep(1000);
           } catch (InterruptedException ex) {
               Logger.getLogger(utyl.class.getName()).log(Level.SEVERE, null, ex);
           }
           utyl u = new utyl();
         //ЛОКАЛЬНЫЕ НАСТРОЙКИ ИМЕЮТ ПРИОРИТЕТ НАД ШАБЛОНОМ. Сценарий:
         //установка уже работала (настройки сохранены в RegSettings.json),
         //затем сменился IP (новая сеть) - живой сервер отвечает «не
         //зарегистрирован», RegProgramID создаёт НОВУЮ регистрацию, и её
         //опции сервер заполняет ШАБЛОНОМ program_options_type. Раньше
         //дальше выполнялся LoadOptions (шаблон), и локальный файл
         //ЗАТИРАЛСЯ шаблонными значениями: все настроенные на установке
         //параметры (каталоги, маски, периоды) сбрасывались к шаблонным,
         //а в БД оставался шаблон. Теперь: проверяем локальные настройки
         //(SavedOptions из RegSettings.json, прочитаны в начале getID);
         //если они есть - записываем ИХ в БД нового ID (UpdateOptions)
         //вместо шаблона, локальный файл сохраняем с ними же (новый ID +
         //локальные опции), программа сразу работает с ними; затем
         //запускается синхронизация (статус New -> SyncController.start).
         if (SavedOptions!=null && SavedOptions.size()>0){
             //Шаблон сервера - только фон: в БД сохраняются параметры,
             //которых НЕТ в локальном файле (добавлены в шаблон позже);
             //при совпадении ключей локальное значение перекрывает шаблон
             HashMap Server_options = u.LoadOptions(ID);
             HashMap merged = new HashMap();
             if (Server_options!=null && Server_options.size()>0){
                 merged.putAll(Server_options);
             }
             merged.putAll(SavedOptions);
             ArrayList data = new ArrayList();
             for (Object key: merged.keySet()){
                 HashMap temp_data = new HashMap();
                 temp_data.put("Parametr", key);
                 temp_data.put("Value", merged.get(key));
                 data.add(temp_data);
             }
             //Запись локальных настроек в БД нового ID ВМЕСТО шаблона
             boolean dbUpdated = u.UpdateOptions(ID, data);
             if (dbUpdated){
                 System.out.println("[getID] Local settings ("+SavedOptions.size()
                         +" params) written to DB instead of template, ID "+ID);
                 web.WebServer.STATUS.log("INFO", "Локальные настройки установки ("
                         + SavedOptions.size() + " параметров) записаны в БД вместо шаблона, ID " + ID,
                         "Local settings (" + SavedOptions.size() + " params) written to DB instead of template, ID " + ID);
                 u.SendLOG("Выполнена регистрация программы ID "+ID+" Серийный номер установки "+Serial+" IP "+getIPLocal()
                         +". Локальные настройки ("+SavedOptions.size()+" параметров) записаны в БД вместо шаблона. Настройки сохранены локально в "+LocalRegSettings.FILE_NAME);
             }
             else {
                 //UpdateOptions не прошёл (сеть/сбой сервера): локальные
                 //настройки пишутся в RegPaths.info - при следующем запуске
                 //(статус Work) существующий механизм JavaSync2.main донесёт
                 //их до БД (UpdateOptions из RegPaths.info -> рестарт)
                 CSV.write(data,"RegPaths.info");
                 System.err.println("[getID] UpdateOptions failed - local settings saved to RegPaths.info, DB push deferred to next start, ID "+ID);
                 web.WebServer.STATUS.log("WARN", "Локальные настройки не записаны в БД (сервер не принял UpdateOptions) - сохранены в RegPaths.info, будут записаны при следующем запуске, ID "+ID,
                         "Local settings not written to DB (UpdateOptions failed) - saved to RegPaths.info, deferred to next start, ID "+ID);
                 u.SendLOG("Выполнена регистрация программы ID "+ID+" Серийный номер установки "+Serial+" IP "+getIPLocal()
                         +". Локальные настройки сохранены в RegPaths.info (сервер не принял обновление опций), будут записаны в БД при следующем запуске.");
             }
             //Программа сразу работает с локальными настройками (приоритет
             //над шаблоном); локальный файл - с НОВЫМ ID и локальными опциями
             ClassConstants.set_Options(merged);
             JavaSync2.applyTimingFromOptions(merged);
             LocalRegSettings.save(ID, Serial, getIPLocal(), "JavaSync2", merged);
             System.out.println("Local settings (priority over template) saved to "+LocalRegSettings.FILE_NAME);
         }
         else {
         //Локальных настроек нет (новая установка): опции новой
         //регистрации - шаблон с сервера (прежнее поведение)
         HashMap Temp_options = u.LoadOptions(ID);
         if (Temp_options!=null && Temp_options.size()>0){
         ArrayList data = new ArrayList();
         for (Object key: Temp_options.keySet()){
             HashMap temp_data = new HashMap();
             temp_data.put("Parametr", key);
             temp_data.put("Value", Temp_options.get(key));
             data.add(temp_data);
                
         }
         CSV.write(data,"RegPaths.info");
         //Дополнительное сохранение настроек локально в JSON файл
         LocalRegSettings.save(ID, Serial, getIPLocal(), "JavaSync2", Temp_options);
         System.out.println("Local settings saved to "+LocalRegSettings.FILE_NAME);
         u.SendLOG("Выполнена регистрация программы ID "+ID+" Серийный номер установки "+Serial+" IP "+getIPLocal()+". Настройки сохранены локально в "+LocalRegSettings.FILE_NAME);
         }
         else {
             //Опции загрузить не удалось - сохраняем ID локально без опций
             LocalRegSettings.save(ID, Serial, getIPLocal(), "JavaSync2", null);
         }
         }
         OptionsSync.setStatusID("New");   
      }
      if (ID==null){
          ID="";
      }
      ClassConstants.set_ID(ID);
      return ID;
  }
  /**
   * Обновляет опции программы в БД из локального файла
   * @param ID
   * @param data
   * @return
   */
  public boolean UpdateOptions(String ID, ArrayList data){
      boolean result=  false;
      if (ID==null || ID.trim().length()==0){
          //Пустой ID: обновлять нечего (нет регистрации) — сервер с пустым
          //ID «обновил» бы ноль строк и вернул бы статус True
          return result;
      }
      HashMap out = new HashMap();
      out.put("ID", ID);
      //Символы «\» в значениях настроек СЪЕДАЮТСЯ при сохранении: сервлет
      //Programs на сервере подставляет значения в MySQL строковым ЛИТЕРАЛОМ,
      //а MySQL в литералах интерпретирует «\x» как «x» (\→ пропадает, \' → ',
      //\\ → \). Поэтому «.+\.mdb» ложилось в БД как «.+.mdb», «C:\Dir» — как
      //«C:Dir». Компенсация на клиенте: удваиваем «\» в значениях ПЕРЕД
      //отправкой — сервер «съедает» один уровень, в БД сохраняется исходное
      //значение. Удвоение симметрично: реально набранные «\\» превращаются в
      //«\\\\» и после съедания остаются «\\». Если сервер перейдёт на
      //PreparedStatement (экранирование на его стороне), это удвоение
      //нужно убрать (одна строка ниже).
      out.put("Options", doubleBackslashesInValues(data));
      out.put("Command", "UpdateOptions");
      long t0 = System.currentTimeMillis();
      HashMap te = (HashMap)Send.Data(out,"Programs", ServerIP, ServerPort);
      long dt = System.currentTimeMillis() - t0;
      JavaSync2.TimingLog("UpdateOptions/Programs (" + dt + " ms) → " + (te != null ? "OK" : "null"));
      if (te != null && te.get("Status") != null && te.get("Status").toString().equals("True")){
          result=  true;
      }
      else {
          result= false;
      }
      return result;
  }

  /**
   * Удваивает символы «\» в полях Value строк настроек перед отправкой на
   * сервер (см. UpdateOptions — компенсация съедания «\» строковым
   * литералом MySQL на сервере). Строки без «\» не изменяются, ключи
   * Parametr не трогаются, не-HashMap строки проходят как есть.
   * @param data список HashMap {Parametr, Value}
   * @return новый список с исправленными значениями
   */
  static ArrayList doubleBackslashesInValues(ArrayList data){
      if (data == null) {
          return null;
      }
      ArrayList fixed = new ArrayList();
      for (Iterator it = data.iterator(); it.hasNext();) {
          Object row = it.next();
          if (row instanceof HashMap) {
              HashMap src = (HashMap) row;
              HashMap copy = new HashMap();
              for (Iterator e = src.entrySet().iterator(); e.hasNext();) {
                  Map.Entry en = (Map.Entry) e.next();
                  Object v = en.getValue();
                  if (v instanceof String && "Value".equals(en.getKey())) {
                      copy.put(en.getKey(), ((String) v).replace("\\", "\\\\"));
                  } else {
                      copy.put(en.getKey(), v);
                  }
              }
              fixed.add(copy);
          } else {
              fixed.add(row);
          }
      }
      return fixed;
  }
  /**
   * Отправка событий состояния установки (Start/Stop) на сервер.
   *
   * Сервлет Programs (команда StateEvent) пишет строку в таблицу
   * installation_state_log: Event, Message, DateTime, Serial, IP, ID.
   * Таблица создаётся на сервере автоматически при первом событии.
   * Асинхронно (fire-and-forget) как SendError: не блокирует запуск и
   * завершение программы.
   *
   * @param Event "Start" | "Stop"
   * @param Message сообщение события (например, причина остановки)
   */
  public boolean SendStateEvent(final String Event, final String Message) {
      try {
          final HashMap temp = new HashMap();
          final String ID = getID();
          temp.put("ID", ID);
          temp.put("Program_ID", ID);
          temp.put("IP", getIPLocal());
          temp.put("Event", Event);
          temp.put("Message", Message);
          temp.put("DateTime", getDateTimeString());
          String Serial;
          try {
              Serial = OptionsSync.getConfig().get("Serial#").toString();
          } catch (Throwable ex) {
              Serial = LocalRegSettings.getValue("Serial");
          }
          if (Serial == null || Serial.trim().length() == 0) {
              Serial = "-------";
          }
          temp.put("Serial", Serial);
          temp.put("Command", "StateEvent");
          Thread sender = new Thread(new Runnable() {
              public void run() {
                  long t0 = System.currentTimeMillis();
                  Object te = Send.Data(temp, "Programs", ServerIP, ServerPort);
                  long dt = System.currentTimeMillis() - t0;
                  JavaSync2.TimingLog("StateEvent/" + Event + " (" + dt + " ms) → "
                          + (te != null ? te.toString() : "null"));
                  if (te == null) {
                      // Сервер недоступен: в журнал программы (web-страница /log)
                      web.WebServer.STATUS.log("WARN", "Событие " + Event
                              + " не отправлено (сервер недоступен): " + Message,
                              "State event " + Event + " not sent (server unavailable): " + Message);
                  }
              }
          }, "state-event-sender");
          sender.setDaemon(true);
          sender.start();
          return true;
      } catch (Throwable ex) {
          System.err.println("SendStateEvent: " + ex);
          return false;
      }
  }
  /**
   * Отправка сообщений об ошибке выполнения.
   * Асинхронно (fire-and-forget): не блокирует старт/синхронизацию,
   * т.к. ErrorLog_Servlet на сервере может занимать ~20 с.
   * @param Messag
   * @return 
   */
  public  boolean SendError(String Messag){
      try {
          final HashMap temp = new HashMap();
          final String ID = getID();
          temp.put("ID", ID);
          temp.put("IP", getIPLocal());
          temp.put("Type", "Sync");
          temp.put("Date", getDateTimeString());
          temp.put("Message", Messag);
          String Serial = OptionsSync.getConfig().get("Serial#").toString();
          temp.put("FROM", Serial + "@npk2.morion");
          final String ip = ServerIP;
          final int port = ServerPort;
          new Thread(new Runnable() {
              public void run() {
                  long t0 = System.currentTimeMillis();
                  Object resp = Send.Data(temp, "ErrorLog_Servlet", ip, port);
                  long dt = System.currentTimeMillis() - t0;
                  JavaSync2.TimingLog("ErrorLog_Servlet async (" + dt + " ms) → "
                          + (resp != null ? "OK" : "null"));
              }
          }, "SendError-async").start();
          return true;
      } catch (Exception ex) {
          System.err.println("Error of sending Message");
          return false;
      }
  }
  /**
   * Отправка лог сообщений.
   * Асинхронно (fire-and-forget): не блокирует старт/синхронизацию,
   * т.к. Log_Servlet на сервере может занимать ~20 с.
   * @param Messag
   * @return 
   */
   public  boolean SendLOG(String Messag){
      try {
          final HashMap temp = new HashMap();
          final String ID = getID();
          temp.put("ID", ID);
          temp.put("IP", getIPLocal());
          temp.put("Type", "Sync");
          temp.put("Date", getDateTimeString());
          temp.put("Message", Messag);
          temp.put("LogType", "Sync_LOG");
          String Serial = OptionsSync.getConfig().get("Serial#").toString();
          temp.put("FROM", Serial + "@npk2.morion");
          final String ip = ServerIP;
          final int port = ServerPort;
          new Thread(new Runnable() {
              public void run() {
                  long t0 = System.currentTimeMillis();
                  Object resp = Send.Data(temp, "Log_Servlet", ip, port);
                  long dt = System.currentTimeMillis() - t0;
                  JavaSync2.TimingLog("Log_Servlet async (" + dt + " ms) → "
                          + (resp != null ? "OK" : "null"));
              }
          }, "SendLOG-async").start();
          return true;
      } catch (Exception ex) {
          System.err.println("Error of sending Message");
          return false;
      }
  }
   
  
   /**
    * Загрузка опцций программы синхронизации
    * @param ID
    * @return 
    */
  public  HashMap LoadOptions(String ID){
      HashMap data;
      data = ClassConstants.get_Options();
      if (ID==null || ID.trim().length()==0){
          //Пустой ID (нет регистрации) — запрос опций бессмыслен: сервер
          //читает Program_Options_Service по ID, пустой ID даёт ПУСТУЮ карту.
          //Раньше пустая карта кэшировалась в ClassConstants навсегда: после
          //успешной регистрации опции уже не перечитывались («Options Table»
          //оставалась пустой до перезапуска программы).
          JavaSync2.TimingLog("LoadOptions skipped: empty program ID");
          return data;
      }
      if (data==null){
          long t0 = System.currentTimeMillis();
          Object t=Send.Data(ID, "LoadOptions", ServerIP, ServerPort);
          long dt = System.currentTimeMillis() - t0;
          if (t!=null){
              data=(HashMap)t;
              //Пустой ответ сервера не кэшируем: у незарегистрированного ID
              //(или при сбое сервера) LoadOptions отвечает пустой картой —
              //кэш «заморозил» бы её до перезапуска, а регистрация дальше
              //по потоку должна увидеть null и перечитать опции заново
              if (data==null || data.isEmpty()){
                  data = null;
              } else {
                  ClassConstants.set_Options(data);
                  // Применяем Timing_ON до печати, чтобы выключенный флаг сразу глушил лог
                  JavaSync2.applyTimingFromOptions(data);
              }
          }
          JavaSync2.TimingLog("LoadOptions (" + dt + " ms) ID=" + ID + (t == null ? " → null" : " → OK"));
      } else {
          JavaSync2.applyTimingFromOptions(data);
          JavaSync2.TimingLog("LoadOptions from ClassConstants cache");
      }
      return data;
  }
  /**
   * Принудительная загрузка опций с обновлением текущих
   * @param ID
   * @return 
   */
  public HashMap ForceLoadOptions(String ID){
       HashMap data;
      if (ID==null || ID.trim().length()==0){
          //Пустой ID (нет регистрации): сервер вернёт пустую карту, а запись
          //«null при ошибке» ниже уводила бы поток в SendError с рекурсией
          //getID -> SendError -> getID (SendError требует ID программы)
          JavaSync2.TimingLog("ForceLoadOptions skipped: empty program ID");
          return ClassConstants.get_Options();
      }
      long t0 = System.currentTimeMillis();
      Object t=Send.Data(ID, "LoadOptions", ServerIP, ServerPort);
      long dt = System.currentTimeMillis() - t0;
      if (t!=null){
          data=(HashMap)t;
          if (data==null || data.isEmpty()){
              //Пустая карта = опций у ID нет (нет регистрации/сбой сервера):
              //не кэшируем и не считаем ошибкой — оставляем прежние опции
              data = ClassConstants.get_Options();
          } else {
              ClassConstants.set_Options(data);
          }
          JavaSync2.applyTimingFromOptions(data);
      }
      else {
          data = ClassConstants.get_Options();
          JavaSync2.applyTimingFromOptions(data);
          SendError("Ошибка обновления опций программы ID "+getID()); 
      }
      JavaSync2.TimingLog("ForceLoadOptions (" + dt + " ms) ID=" + ID + (t == null ? " → null" : " → OK"));
      return data;
  }
 /**
  * Печать таблицы настроек синхзронизации
  * @param table 
  */
  public static void printTableOptions(HashMap table){
      if (isXP())
      {
         System.out.println("Options Table"); 
      }else {
        System.out.println("\u001B[31mOptions Table");   
      }
       
         TableList tl = new TableList(2, "Parameter", "Value").sortBy(0).withUnicode(false);
         for (Object entry : table.entrySet()) {
             Map.Entry nr =(Map.Entry)entry;
             tl.addRow(nr.getKey().toString(), nr.getValue().toString());  
        }
//**********************************************************************************************
         tl.print();

      
  }

  /**
   * Каталоги локальных файлов из опций программы: ключ -> создаются
   * при отсутствии (см. ensureOptionDirectories). ServerFileDirectory не
   * входит — это ИМЯ папки на сервере, а не локальный путь.
   */
  public static final String[] DIRECTORY_OPTION_KEYS = {
      "SetupFileDirectory",      // настройки/профили (корень набора)
      "RunFileDirectory",        // очередь измерений
      "ArchiveLocalDirectory",   // локальный архив
      "CalibratonDirectory",     // калибровки
      "RunFile",                 // Run-файлы (Current1.mdb / TTSProduction.mdb)
      "MeasureFilesDirectory",   // обработанные замеры (Excel)
      "OriginalFilesDirectory",  // оригиналы файлов
      "OptionsFileDirectory"     // файлы опций
  };

  /**
   * Создаёт отсутствующие каталоги из опций программы. Смена шаблонных
   * путей (новая регистрация, новый шаблон program_options_type) не должна
   * оставлять циклы синхронизации без каталогов: отсутствующий каталог —
   * не ошибка, а просто ещё не созданный путь («E:\W2200_72739 папка есть.
   * Но даже если её нет — её нужно просто создать»). Каждый созданный
   * каталог виден в консоли и журнале web.
   *
   * @param options карта опций (может быть null — тогда ничего не делаем)
   * @return сколько каталогов создано
   */
  public static int ensureOptionDirectories(HashMap options){
      if (options == null){
          return 0;
      }
      int created = 0;
      for (int i = 0; i < DIRECTORY_OPTION_KEYS.length; i++){
          String key = DIRECTORY_OPTION_KEYS[i];
          Object v = options.get(key);
          if (v == null){
              continue;
          }
          String path = v.toString().trim();
          if (path.length() == 0 || path.equals("null")){
              continue;
          }
          File dir = new File(path);
          if (dir.exists()){
              continue;
          }
          boolean ok = false;
          try {
              ok = dir.mkdirs();
          } catch (SecurityException sec) {
              ok = false;
          }
          if (ok || dir.exists()){
              created++;
              System.out.println("[Directories] created missing " + key + ": " + path);
              web.WebServer.STATUS.log("INFO",
                      "Создан отсутствующий каталог настроек " + key + ": " + path,
                      "Created missing settings directory " + key + ": " + path);
          }
          else {
              System.err.println("[Directories] FAILED to create " + key + ": " + path
                      + " (нет прав или путь занят файлом)");
              web.WebServer.STATUS.log("ERROR",
                      "Не удалось создать каталог " + key + ": " + path
                              + " (нет прав или путь занят файлом) — проверьте опции программы",
                      "Failed to create directory " + key + ": " + path
                              + " (no permission or path is occupied by a file) - check program options");
          }
      }
      return created;
  }

  /**
   * Тип настроек, которые загружает программа: код набора файлов установки
   * Setup_M_Type (machines.Setup_M_Type ?? machines.M_Type, см. getSetupType).
   * Печатается при загрузке настроек в консоль и журнал web и запоминается
   * в WebStatus.setupType для страницы «Обзор» (/api/status: setup_type).
   *
   * @return код набора либо null, если карту машины получить не удалось
   */
  public String printSetupType(String ID){
      String setupType;
      String machineType = null;
      try {
          setupType = getSetupType(ID);
          HashMap machine = ClassConstants.get_Machine();
          if (machine != null && machine.get("Type") != null){
              machineType = machine.get("Type").toString();
          }
      } catch (Throwable t) {
          //карта машины недоступна (сервер не ответил): тип не определён —
          //это не должно останавливать загрузку, цикл установки повторит
          //запрос и заполнит значение
          System.err.println("Setup_M_Type: не определён (" + t + ")");
          web.WebServer.STATUS.log("WARN",
                  "Тип настроек установки (Setup_M_Type) не определён: сервер не отдал карту машины — будет определён циклом файлов установки",
                  "Setup settings type (Setup_M_Type) unknown: server did not return the machine card - the setup files cycle will resolve it");
          return null;
      }
      String extra = machineType != null ? " (тип машины M_Type=" + machineType + ")" : "";
      System.out.println("Setup_M_Type: " + setupType + extra
              + " — тип настроек: код набора файлов установки");
      web.WebServer.STATUS.setupType = setupType == null ? "" : setupType;
      web.WebServer.STATUS.log("INFO",
              "Загружены настройки установки: тип настроек Setup_M_Type=" + setupType + extra
                      + " — код набора файлов установки, по которому сравниваются и скачиваются файлы",
              "Setup settings loaded: setup type Setup_M_Type=" + setupType + extra
                      + " - setup files set code used for comparison and download");
      return setupType;
  }

  public static void printTableUpdateFilesList(ArrayList table){
      if (isXP())
      {
         System.out.println("Updated files table"); 
      }else {
        System.out.println("\u001B[32mUpdated files table");   
      }
       
      TableList tl = new TableList(8, "Name", "Size","Size Local","Version","MD5","MD5 Local","Folder", "Updated").sortBy(0).withUnicode(false);
       
        for (Iterator it = table.iterator(); it.hasNext();)
        {
            HashMap key = (HashMap)it.next();
            String Folder;
            if (key.get("Folder")!=null){
                Folder = key.get("Folder").toString();
            }
            else {
                Folder="";
            }
            tl.addRow(key.get("Name").toString(), key.get("Size").toString(),key.get("Size_Local").toString(),key.get("Version").toString(),key.get("MD5").toString(),key.get("MD5_Local").toString(),Folder, key.get("Update").toString());
        }
//**********************************************************************************************
         tl.print();

      
  }
  public  boolean setStatus(String ID){
      boolean f;
     long t0 = System.currentTimeMillis();
     Object tt = Send.Data(ID, "setStatus", ServerIP, ServerPort);
     long dt = System.currentTimeMillis() - t0;
     JavaSync2.TimingLog("setStatus (" + dt + " ms) ID=" + ID + " → " + (tt != null ? tt.toString() : "null"));
     String res="";
     if (tt!=null){
       res=tt.toString();  
     }
     f = res.equals("True");
      if (!f){
          System.err.println("[setStatus] Failed to update online status in program_status ID "+ID+" Server response: "+(tt==null?"no connection":res));
      }
      return f;
  }
  public  void deleteFileFromServer(HashMap FileName,String Path){
      FileName.put("Path", Path);
      Send.Data(FileName, "DeleteFromServer", ServerIP, ServerPort);
      
  }

 private HashMap getMachine(String ID){
     HashMap result;
     result=ClassConstants.get_Machine();
     //Кэш заполнялся ОДИН раз на запуск JVM: если клиент стартовал ДО
     //обновления сервера (или до ALTER TABLE machines.Setup_M_Type), в
     //кэше нет ключа Setup_Type, и код НАБОРА файлов установки
     //(utyl.getSetupType) навсегда вырождался в M_Type — сервер вёл набор
     //27 (Setup_M_Type), а клиент сравнивал и скачивал набор 1. При
     //отсутствии ключа кэш обновляется с сервера: после обновления
     //сервера клиент самоисправляется следующим циклом без перезапуска
     if (machineCacheNeedsRefresh(result)){
         long t0 = System.currentTimeMillis();
         Object temp = Send.Data(ID, "getMachineServlet", ServerIP, ServerPort);
         long dt = System.currentTimeMillis() - t0;
         JavaSync2.TimingLog("getMachineServlet (" + dt + " ms) ID=" + ID + (temp == null ? " → null" : " → OK"));
         if (temp!=null){
             result=(HashMap)temp;
             ClassConstants.set_Machine(result);
         }
         else if (result==null) {
              SendError("Не возможно определить тип установки ID " +getID());   
         }
     } else {
         JavaSync2.TimingLog("getMachine from ClassConstants cache");
     }
     return result;
 }

 /**
  * Кэш машины требует обновления с сервера: он пуст или получен от
  * СТАРОГО сервера без ключа Setup_Type (код набора файлов установки).
  * Ср. resolveSetupType: «null» строкой и пробелы = значение отсутствует.
  */
 static boolean machineCacheNeedsRefresh(HashMap machine){
     if (machine == null){
         return true;
     }
     Object st = machine.get("Setup_Type");
     if (st == null){
         return true;
     }
     String s = st.toString().trim();
     return s.length() == 0 || s.equals("null");
 }
 public  String getMachineType(String ID){
     String result;
     HashMap temp=getMachine(ID);
     result=temp.get("Type").toString();
     return result;
 }
 public  String getMachineID(String ID){
     String result;
     HashMap temp=getMachine(ID);
     result=temp.get("M_ID").toString();
     return result;
 }

 /**
  * Код НАБОРА файлов установки (machines.Setup_M_Type ?? machines.M_Type).
  *
  * Раздельные Setup-файлы Saunders старого/нового формата: колонка
  * machines.Setup_M_Type (миграция в репозитории сервера Main,
  * sql/2026-12-23_machines_setup_m_type.sql) выделяет установке отдельный
  * набор файлов установки, НЕ меняя machines.M_Type — код M_Type менять
  * нельзя: он уходит в данные измерений (MeasureSQL пишет его в psi_data),
  * DashBoard_New выбирает по нему конфигурации протоколов. Сервер
  * возвращает резолвнутый код в ключе Setup_Type ответа getMachineServlet
  * (testSetupFiles/Write_Setup_Files на сервере ведут набор по тому же
  * коду); на старом сервере (ключа нет) и при пустой колонке — M_Type,
  * как раньше. Используется ТОЛЬКО циклом файлов установки
  * (syncSetupFiles); данные измерений и калибровки ведутся как прежде.
  */
 public  String getSetupType(String ID){
     HashMap temp=getMachine(ID);
     return resolveSetupType(temp.get("Setup_Type"), temp.get("Type"));
 }

 /** Резолв кода набора Setup-файлов: setupType ?? machineType (см. getSetupType).
  *  Public: код набора для web-страницы «Файлы набора» (web.WebSetupFiles)
  *  из кэша машины, без сетевых вызовов. */
 public static String resolveSetupType(Object setupType, Object machineType){
     if (setupType != null && setupType.toString().trim().length() > 0
             && !setupType.toString().trim().equals("null")) {
         return setupType.toString().trim();
     }
     return machineType == null ? null : machineType.toString();
 }
 
 public  void saveToDisk(HashMap file,String Path){
     FileOutputStream fos;
        try {
            if (file!=null){
                if (file.size()>0){
                     fos = new FileOutputStream(createPath(file,Path));
                     byte[] newFileData=(byte[])file.get("File");
                     fos.write(newFileData, 0, newFileData.length);
                     fos.flush();
                     fos.close();  
                     fos=null;
                     System.gc();
                }
            }
        } catch (FileNotFoundException ex) {
           SendError("Не найден файл "+file.get("FileName").toString()+" Путь "+createPath(file,Path));
        } catch (IOException ex) {
            SendError("Ошибка сохранения файла "+file.get("FileName").toString()+" Путь "+createPath(file,Path));
        }
     
 }
  public  boolean  deleteFileMask(String fileName,String path){
          boolean f1= false;
          FileMask fm= new FileMask(fileName);
         String mask=fm.getPointIndex(fileName);
         File f = new File(path);
         String files[] = f.list(new FileMask(mask));
        if (files!=null){
        for (String file : files) {
            File g = new File(joinPath(path, file));
            //Ограниченное число попыток: раньше бесконечный цикл на занятом
            //файле останавливал поток синхронизации навсегда (sleep 5000
            //без счётчика попыток)
            int attempts=0;
            while (!g.delete() && attempts<3){
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
                attempts++;
            }
            g.delete();
            if (g.exists()){
                System.err.println("[utyl.deleteFileMask] file is locked, not deleted (retry in next cycle): "+joinPath(path,file));
            }
        }
        }
        File f2= new File(joinPath(path, fileName));
        if (!f2.exists()){
        f1=true;
        }
        return f1;

    }

  /**
   * Соединяет каталог и имя файла с разделителем текущей ОС. Раньше везде
   * был жёсткий "\" — на Linux такие пути превращались в имя файла с
   * бэкслешем, файлы «не находились» и цикл молча ничего не делал.
   */
  public static String joinPath(String dir, String name){
      if (dir == null || dir.length() == 0) {
          return name;
      }
      char last = dir.charAt(dir.length() - 1);
      if (last == '/' || last == '\\') {
          return dir + name;
      }
      return dir + File.separator + name;
  }
 
   /**
    * Полный путь сохранения файла набора: корень + под-папки из Path строки
    * набора. «...» (пусто/NULL) — файл в корне набора. Под-папки бывают
    * вложенными («Sub1\Sub2»); «/» в Path (строки, вставленные в БД вручную)
    * приводится к разделителю ОС. Каталог создаётся (mkdirs). Раньше путь
    * строился жёстким "\", NULL Path ронял NPE и каталоги под-папок могли
    * не создаться — файл набора с под-папками не записывался на диск.
    */
   private static String createPath(HashMap data,String Path){
        String result = "";
        StringBuilder builder = new StringBuilder();
        if (Path != null){
            builder.append(Path);
        }
        Object rowPath = data.get("Path");
        if (rowPath != null){
            //под-папки: «/» и «\» приводятся к разделителю ОС (пути в БД
            //писались по-виндовому; только в Path строки, корень не трогаем)
            String sub = rowPath.toString().replace('/', File.separatorChar)
                    .replace('\\', File.separatorChar).trim();
            if (sub.length() > 0 && !sub.equals("...")){
                if (builder.length() > 0){
                    char last = builder.charAt(builder.length() - 1);
                    if (last != '/' && last != '\\'){
                        builder.append(File.separator);
                    }
                }
                builder.append(sub);
            }
        }
        if (builder.length() > 0){
            File f= new File(builder.toString());
            if (!f.exists() && !f.mkdirs() && !f.exists()){
                //mkdirs не сработал (нет прав/путь занят): открытие
                //FileOutputStream даст FileNotFoundException, но причину
                //(каталог не создан) фиксируем сразу и по имени каталога
                System.err.println("[utyl.createPath] mkdirs failed: " + builder.toString());
            }
        }
        builder.append(File.separator).append(data.get("FileName").toString());
        result=builder.toString();
        return result;
    }

  /** Полный путь сохранения файла набора (для web-страницы «Файлы набора»:
   *  после saveToDisk проверяется существование файла). См. createPath. */
  public static String setupSavePath(HashMap file,String Path){
      return createPath(file, Path);
  }
    public   boolean  deleteFile(String fileName){
          boolean f1= false;
         File f = new File(fileName);
         //Ограниченное число попыток: раньше БЕСКОНЕЧНЫЙ цикл на занятом
         //(удерживаемом программой установки) или отсутствующем файле
         //зависал поток синхронизации НАВСЕГДА — цикл файлов установки
         //переставал выполняться, SETUP_LOCK оставался захваченным, и вызов
         //Sync_Setup_Files_Servlet (перенос staging в основную таблицу по
         //команде администратора) не происходил. Занятый файл удаляется
         //следующим циклом (как в deleteFileMask)
         if (f.exists()){
             int attempts=0;
             while (!f.delete() && attempts<3){
                 try {
                     Thread.sleep(2000);
                 } catch (InterruptedException ex) {
                     Thread.currentThread().interrupt();
                     break;
                 }
                 attempts++;
             }
             f.delete();
             if (f.exists()){
                 System.err.println("[utyl.deleteFile] файл занят, не удалён (будет удалён при следующем цикле): "+fileName);
             }
         }
        File f2= new File(fileName);
        if (!f2.exists()){
        f1=true;
        }
        return f1;
    }
    
    // Метод проверки возможности преобразования строки в double
    public static boolean isValidDouble(String str) {
        try {
            Double.parseDouble(str);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
  
}
