/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;


/**
 *
 * @author dima
 */
public class Connection {

/**
 * Подключается к серверу приложений используя IP/Port и пытается получить список активных серверов
 * Если список получен сохраняет его в Options.ServerList
 * @param IP
 * @param Port
 * @return 
 */    
public static boolean ConnectToApps(String IP, Integer Port){
        boolean er=false;
        Servers.Apps.Operations  t= new Servers.Apps.Operations(IP,Port);
        ArrayList servers=t.getServerList("Aplication");
     if (servers==null){
         er = true;
     }    
     else {
         if (servers.isEmpty()){
             er = true;
         }
         else {
             Options.ServerList.setServerList("Application", servers);
             // Пингуем ВСЕ серверы списка, а не только Active==1: список мог
             // прийти от резервного/другого сервера, в БД которого у чужих
             // строк Active=0 и Online=0. Без собственного пинга клиент (и
             // web-интерфейс) показывал бы сырые значения чужой БД — «Офлайн»
             // и пустое время доступа — для серверов, с которыми он реально
             // соединяется. testServerList(false) измеряет каждую строку.
             Servers.Apps.Operations.testServerList(false);
             OptionsSync.setServerList(servers);
         }
     }
        return er;
    }
/**
 * Создает HashMap типа сервер по IP и порту сервера
 * @param IP - IP сервера
 * @param Port - порт сервера
 * @return Сервер
 */
static HashMap CreateServerMap(String IP, Integer Port){
    HashMap result = new HashMap();
    result.put("IP", IP);
    result.put("Port", String.valueOf(Port));
    result.put("Online", "1");
    result.put("Active", "1");
    result.put("AccessTime", "1000");
    return result;
}
/**Проверяет все доступные сервера и выбирает сервер с ниамменьшим временем доступа
 * 
 * @return  Error если нет рабочих серверов в списке
 */
public static boolean TestServers(){
    boolean Error=false;
    HashMap server = OptionsSync.getServer();// Получаем начальный текущий сервер
        if (server==null){
            ArrayList list=OptionsSync.getServerList();
            if(list==null || list.isEmpty()){
                Error = TestServers(OptionsSync.getConfig());
            }
            else {
                for (Object row:list){
                    HashMap tempserver = (HashMap)row;
                    Error=ConnectToApps(tempserver.get("IP").toString(), Integer.parseInt(tempserver.get("Port").toString()));
                    if (!Error){
                        // начальный AccessTime — от проверенного сервера (1000 мс),
                        // а не от самой записи списка: иначе запись сравнивается
                        // со своим же только что измеренным временем и никогда
                        // не выбирается
                        server = getFastServer(CreateServerMap(tempserver.get("IP").toString(),
                                Integer.parseInt(tempserver.get("Port").toString())));
                        break;
                    }
                }
            }
        }
        else {
            Error=ConnectToApps(server.get("IP").toString(), Integer.parseInt(server.get("Port").toString()));
            if (Error){
                 for (Object row:OptionsSync.getServerList()){
                    HashMap tempserver = (HashMap)row;
                    Error=ConnectToApps(tempserver.get("IP").toString(), Integer.parseInt(tempserver.get("Port").toString()));
                    if (!Error){
                        server = getFastServer(CreateServerMap(tempserver.get("IP").toString(),
                                Integer.parseInt(tempserver.get("Port").toString())));

                        break;
                    }
                }
                 if (Error){
                     Error = TestServers(OptionsSync.getConfig());
                 }
            }
        }

    OptionsSync.setActive(Error);
    return Error;
}
/**
 * Получает список серверов с указанного сервера и проверят их на время доступа
 * Выдается сервер с наименьшим временмм доступа
 * @param server - сервер HashMap
 * @return  -  сервер HashMap с наименьшим временм доступа
 */
public static HashMap getFastServer(HashMap server){
    HashMap result = new HashMap();
    long AccesTime = Long.valueOf(server.get("AccessTime").toString());
    boolean Error=ConnectToApps(server.get("IP").toString(), Integer.parseInt(server.get("Port").toString()));
     ArrayList s=OptionsSync.getServerList();
   if (!Error){  
     for (Object row:s)
            {  
                  HashMap tempserver=(HashMap)row;
                  boolean onl;
                  onl = tempserver.get("Online").toString().equals("true") || tempserver.get("Online").toString().equals("1");
                      if (onl)
                      {
//*************************************************** Для отладки  *****************************************************************
// Выбор сервера с ID == 1 (локального тестового) убран: он назначал активным
// тестовый сервер на всех установках. Тестовый сервер теперь выбирается явно
// режимом «Локальный» (ServerSettings.json / страница «Сервер» web-интерфейса)
//*******************************************************************Для работы *******************************************************
                        if (tempserver.containsKey("AccessTime")){

                        }
                        else {
                            tempserver.put("AccessTime", "99999");
                        }

                         if (AccesTime>Long.valueOf(tempserver.get("AccessTime").toString()))
                          {
                                    OptionsSync.setServer(tempserver);
                                    result = tempserver;
                                    AccesTime = Long.valueOf(tempserver.get("AccessTime").toString());
                           }


 //***************************************************************************************
                       }
             }
   }
    return result;
}
/**
 * Получает список серверов и тестирует его
 * Устанавливая активный сревер а также полный список серверов
 * @param config
 * @return 
 */
 public static boolean TestServers(LinkedHashMap config){
        boolean Error=false;
        String AppServerIP=config.get("Application_Server_Main").toString();
        Integer AppServerPort=Integer.valueOf(config.get("Application_Server_Main_Port").toString());
        Error =ConnectToApps(AppServerIP,AppServerPort);
        if (Error){
            AppServerIP=config.get("Application_Server_Reserv").toString();
            AppServerPort=Integer.valueOf(config.get("Application_Server_Reserv_Port").toString());
            Error=ConnectToApps(AppServerIP,AppServerPort);   
            if (Error)
              {
                  System.out.print(Color.RED);
                  System.out.print("Change configuration file Apllication servers are not in use!!!");
                   System.out.print(Color.RESET);
              }
        }
      if (!Error)
      {
        getFastServer(CreateServerMap(AppServerIP, AppServerPort));
      }
       OptionsSync.setActive(Error);
       return Error; 
    }
 
 public static void printServersTable(){
     System.out.println();
     System.out.print(Color.RED_BOLD);
     System.out.println("Servers Table"); 
     System.out.print(Color.CYAN_BOLD);
     ArrayList servers = OptionsSync.getServerList();
         //при недоступных серверах список может быть null — раньше здесь
         //падал весь запуск программы (NPE до старта циклов синхронизации)
         if (servers == null || servers.isEmpty()) {
             System.out.println("(server list unavailable - no server responded)");
             return;
         }
         TableList tl = new TableList(5, "IP", "Port", "Online","Active", "AccessTime").sortBy(0).withUnicode(false);
         for (Object row : servers) {
             HashMap nr =(HashMap)row;
             if (!nr.containsKey("AccessTime")){
                 nr.put("AccessTime", "99999");
             }
             tl.addRow(nr.get("IP").toString(), nr.get("Port").toString(), nr.get("Online").toString(), nr.get("Active").toString(), nr.get("AccessTime").toString());
             
        }
//**********************************************************************************************
         tl.print();
      System.out.println(Color.RESET);   
 }
}
