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
