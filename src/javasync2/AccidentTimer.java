/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.util.HashMap;
import java.util.Timer;
import java.util.TimerTask;

/**
 *
 * @author dima
 */
public class AccidentTimer extends TimerTask{
private String server;
private int Port;
    AccidentTimer (){
        utyl u = new utyl();
        HashMap servers=OptionsSync.getServer();
        server=servers.get("IP").toString();
        Port=Integer.valueOf(servers.get("Port").toString());
    }
    @Override
    public void run() {
          utyl u = new utyl();
        HashMap servers=OptionsSync.getServer();
        server=servers.get("IP").toString();
        Port=Integer.valueOf(servers.get("Port").toString());
      if (OptionsSync.getActive()){  
          
         HashMap Options=u.ForceLoadOptions(u.getID());
        long currentTime=System.currentTimeMillis();
        long test = currentTime-ClassConstants.get_Sync_Sync();
        if (test>15*60*1000){
             Timer timer = new Timer();
           SyncFiles sync = new SyncFiles(u.getID(),server,Port);
           timer.schedule(sync, 1000, Integer.valueOf(Options.get("Time").toString())*1000);
           String Mes="Повторный запуск синхронизации файлов ID "+u.getID();
           u.SendError(Mes);
                   
        }
         if(Options.get("SetupFilesSyncronization").toString().equals("1")){
        test=currentTime-ClassConstants.get_Setup_Sync();
         if (test>30*60*1000){
          Timer Run_Sync_Setup= new Timer();
         syncSetupFiles syncSetup= new syncSetupFiles(u.getID(),server,Port);
         Run_Sync_Setup.schedule(syncSetup, 30000,Integer.valueOf(Options.get("Time").toString())*1000*5);
          String Mes="Повторный запуск синхронизации устновочных файлов ID "+u.getID();
           u.SendError(Mes);
        }
         }
   
         if(Options.get("RunsFilesSyncronization").toString().equals("1")){
        if(!u.getMachineType(u.getID()).equals("8")){
          test=currentTime-ClassConstants.get_Runs_Sync();
          if (test>30*60*1000){
           Timer Run_S = new Timer();
         Runs_Sync r = new Runs_Sync(u.getID(),server,Port);
         Run_S.schedule(r, 15000,Integer.valueOf(Options.get("Time").toString())*1000*10);
          String Mes="Повторный запуск синхронизации Run файлов ID "+u.getID();
           u.SendError(Mes);
        }
        } 
         }

        test=currentTime-ClassConstants.getLastStatusTime();
        long tt = 10*60*1000;
        if (u.getMachineType(u.getID()).equals("8")){
            tt=5*60*1000;
        }
        if (test>tt){
         ClassConstants.setStatus(true);
         String Mes="Обновление статуса синхроизации  ID "+u.getID();
           u.SendError(Mes);
        }
      }
      else {
         ClassConstants.set_Runs_Sync();
         ClassConstants.set_Setup_Sync();
         ClassConstants.set_Sync_Sync();
      }
    }
    
}
