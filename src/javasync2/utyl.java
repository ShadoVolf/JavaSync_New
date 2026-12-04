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
             if(Connection.TestServers()){
                ProgramWait(5); 
             }
             else{
                ChangeServer();
             }
        }
        else{
            Connection.getFastServer(OptionsSync.getServer());
            if (!OptionsSync.getServer().get("IP").toString().equals(ServerIP)){
               ChangeServer(); 
            }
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
    SendLOG("Изменен сервер синхрогнизации на IP " + ServerIP+"  PORT:"+ ServerPort);
    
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
                while (!result){
                  result=Connection.TestServers();
                  Thread.sleep(Time*60*1000);
                  count++;
                  System.out.print(Color.RED_BACKGROUND);
                  System.out.print("/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b/b");
                  System.out.print("Waiting for active server... "+String.valueOf(count*5)+" min");
                  System.out.print(Color.RESET);
                }                 
              } catch (InterruptedException ex) {
                SendError("Ошибка приостановки работы приложения");  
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
      Object te = Send.Data(temp,"getProgramID", ServerIP, ServerPort);
      if (te!=null)
        {
          ID=te.toString();
          OptionsSync.setStatusID("Work");
        }
      else 
      {
        //Сервер недоступен. Сначала пытаемся восстановить регистрацию из локального
        //JSON файла настроек, повторную регистрацию выполняем только если файла нет
        String SavedID=LocalRegSettings.getValue(LocalRegSettings.KEY_ID);
        HashMap SavedOptions=LocalRegSettings.getOptions();
        if (SavedID!=null && SavedID.length()>0){
            ID=SavedID;
            if (SavedOptions!=null && SavedOptions.size()>0){
                ClassConstants.set_Options(SavedOptions);
            }
            OptionsSync.setStatusID("Work");
            System.err.println("[getID] Сервер недоступен. Регистрация восстановлена из локального файла "
                    +LocalRegSettings.FILE_NAME+" ID "+ID+" Серийный номер "+Serial+" IP "+getIPLocal());
            ClassConstants.set_ID(ID);
            return ID;
        }
        //Локальных настроек нет - выполняем регистрацию на сервере
        temp.put("Serial", Serial);
         Object tt=Send.Data(temp,"RegProgramID", ServerIP, ServerPort);
         if (tt!=null){
           ID=tt.toString();
         }
         else {
           //Регистрация не удалась (сеть недоступна). Сообщения в БД не отправляем,
           //чтобы не вызвать рекурсию getID -> SendError -> getID
           System.err.println("[getID] Ошибка регистрации на сервере "+ServerIP+":"+ServerPort
                   +" IP "+getIPLocal()+" Серийный номер "+Serial+". Локальный файл настроек "
                   +LocalRegSettings.FILE_NAME+" не найден");
           ClassConstants.set_ID("");
           return "";
         }
           try {
               Thread.sleep(5000);
           } catch (InterruptedException ex) {
               Logger.getLogger(utyl.class.getName()).log(Level.SEVERE, null, ex);
           }
           utyl u = new utyl();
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
      HashMap out = new HashMap();
      out.put("ID", ID);
      out.put("Options", data);
      out.put("Command", "UpdateOptions");
      HashMap te = (HashMap)Send.Data(out,"Programs", ServerIP, ServerPort);
      if (te.get("Status").toString().equals("True")){
          result=  true;
      }
      else {
          result= false;
      }
      return result;
  }
  /**
   * Отправка сообщений об ошибке выполнения
   * @param Messag
   * @return 
   */
  public  boolean SendError(String Messag){
      boolean result=false;
      try {
          HashMap temp = new HashMap();
          String ID=getID();
          temp.put("ID", ID);
          temp.put("IP", getIPLocal());
          temp.put("Type", "Sync");
          temp.put("Date", getDateTimeString());
          temp.put("Message", Messag);
          String Serial=OptionsSync.getConfig().get("Serial#").toString();
          String From =Serial+"@npk2.morion";
          temp.put("FROM", From);
          Send.Data(temp, "ErrorLog_Servlet", ServerIP, ServerPort);
          result=true;
      }
      catch (Exception ex){
          System.err.println("Error of sending Message");
      }
         
      return result;
  }
  /**
   * Отправка лог сообщений
   * @param Messag
   * @return 
   */
   public  boolean SendLOG(String Messag){
      boolean result=false;
      try {
          HashMap temp = new HashMap();
          String ID=getID();
          temp.put("ID", ID);
          temp.put("IP", getIPLocal());
          temp.put("Type", "Sync");
          temp.put("Date", getDateTimeString());
          temp.put("Message", Messag);
          temp.put("LogType", "Sync_LOG");
          String Serial=OptionsSync.getConfig().get("Serial#").toString();
          String From =Serial+"@npk2.morion";
          temp.put("FROM", From);
          Send.Data(temp, "Log_Servlet", ServerIP, ServerPort);
          result=true;
      }
      catch (Exception ex){
          System.err.println("Error of sending Message");
      }
         
      return result;
  }
   
  
   /**
    * Загрузка опцций программы синхронизации
    * @param ID
    * @return 
    */
  public  HashMap LoadOptions(String ID){
      HashMap data;
      data = ClassConstants.get_Options();
      if (data==null){
      Object t=Send.Data(ID, "LoadOptions", ServerIP, ServerPort);
      if (t!=null){
      data=(HashMap)t;
      ClassConstants.set_Options(data);
      }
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
      Object t=Send.Data(ID, "LoadOptions", ServerIP, ServerPort);
      if (t!=null){
      data=(HashMap)t;
      ClassConstants.set_Options(data);
      }
      else {
       data = ClassConstants.get_Options();
       SendError("Ошибка обновления опций программы ID "+getID()); 
      }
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
     Object tt = Send.Data(ID, "setStatus", ServerIP, ServerPort);
     String res="";
     if (tt!=null){
       res=tt.toString();  
     }
     f = res.equals("True");
      if (!f){
          System.err.println("[setStatus] Не удалось обновить статус online в program_status ID "+ID+" Ответ сервера: "+(tt==null?"нет соединения":res));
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
     if (result==null){
     Object temp = Send.Data(ID, "getMachineServlet", ServerIP, ServerPort);  
     if (temp!=null){
         result=(HashMap)temp;
         ClassConstants.set_Machine(result);
     }
     else {
          SendError("Не возможно определить тип установки ID " +getID());   
     }
     }
     return result;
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
        for (String file : files) {
            File g = new File(path+"\\" + file);
            while (!g.delete()){
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ex) {
                   
                }
            }
                    
            g.delete();
        }
        File f2= new File(path+"\\" + fileName);
        if (!f2.exists()){
        f1=true;
        }
        return f1;
          
    } 
 
   private  String createPath(HashMap data,String Path){
        String result = "";
        StringBuilder builder = new StringBuilder();
        builder.append(Path);
        if (!data.get("Path").equals("...")){
            builder.append("\\").append(data.get("Path").toString());
        }
        File f= new File(builder.toString());
        if (!f.exists()){
            f.mkdirs();
        }
        builder.append("\\").append(data.get("FileName").toString());
        result=builder.toString();
        return result;
    }
    public   boolean  deleteFile(String fileName){
          boolean f1= false;
         File f = new File(fileName);
            while (!f.delete()){
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ex) {
                   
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
