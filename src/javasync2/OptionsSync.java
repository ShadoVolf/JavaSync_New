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
    
    
}
