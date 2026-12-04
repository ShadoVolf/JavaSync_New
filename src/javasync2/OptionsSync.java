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
public class OptionsSync {
  
   private static HashMap ApllicationServer;
   private static ArrayList AplicationList;
   private static LinkedHashMap ConfigData;
   private static boolean Active;
   private static String ID_Status;
   private static HashMap LocalAppServer;
   
   /**
    * Возвращает значение активного сервера
    * @return 
    */
   public static HashMap getServer(){
       return ApllicationServer;
   }
   /**
    * Устанавливает активный сервер
    * @param App 
    */
   public static void setServer(HashMap App){ 
     ApllicationServer=App;  
   }
   /**
    * Возвращает список текущих серверов
    * @return 
    */
   public static ArrayList getServerList(){
     return   AplicationList;
   }
   /**
    * Устанавливает список текущих серверов
    * @param list 
    */
   public static void setServerList(ArrayList list){
     AplicationList=list;  
   }
  /**
   * Записывает файл конфигурации в программу
   * @param con 
   */
   public static void setConfig(LinkedHashMap con){
      ConfigData = con;
   }
  /**
   * Возвращает данные конфигурационного файла
   * @return 
   */ 
   public static LinkedHashMap getConfig(){
       return ConfigData;
       
   }
   
   public static boolean getActive(){
       return Active;
   }
   
   public static void setActive(boolean t){
       Active=t;
   }
   public static void setStatusID(String Status){
       ID_Status =Status;
   }
   public static String getStatusID(){
       return ID_Status;
   }
   /**
 * Ищет в AplicationList локальный сервер с ID == 1.
 * Возвращает HashMap или null, если не найден.
 */
public static HashMap getLocalServerFromList() {
    if (AplicationList == null) {
        return null;
    }

    for (Object item : AplicationList) {
        if (!(item instanceof HashMap)) {
            continue;
        }

        HashMap server = (HashMap) item;
        Object id = server.get("ID");

        // Сравнение через String.valueOf, чтобы работать и с Integer 1, и со String "1"
        if (id != null && "1".equals(String.valueOf(id))) {
            return server;
        }
    }

    return null;
}

/**
 * Обновляет LocalAppServer из AplicationList.
 */
public static void updateLocalServer() {
    LocalAppServer = getLocalServerFromList();
} 
/**
    * Возвращает значение активного сервера
    * @return 
    */
   public static HashMap getLocalServer(){
       updateLocalServer();
       return LocalAppServer;
   }
    
}
