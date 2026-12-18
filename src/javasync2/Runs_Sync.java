/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;

/**
 *
 * @author dima
 */
public class Runs_Sync extends TimerTask{
private  HashMap OptionsPro;
private final  String ID;
private  String server;
private  int port;
    Runs_Sync (String ID,String Server,int ServerPort){
        this.ID=ID;
        this.server=Server;
        this.port=ServerPort;
        //ленивая инициализация: конструктор задачи таймера не ходит в сеть
        //(new utyl() + LoadOptions задерживали SyncController.start() и
        //мешали мгновенному старту). Опции и сервер загружаются в теле
        //цикла: LoadOptions читает кэш ClassConstants без сетевых вызовов
        HashMap s=OptionsSync.getServer();
        if (s!=null && s.get("IP")!=null){
            try {
                server=s.get("IP").toString();
                port=Integer.parseInt(s.get("Port").toString());
            } catch (Exception ignore) {
                //останутся переданные значения
            }
        }
    }
    @Override
    public void run() {
        try {
            testRunFiles();
        } catch (Throwable t) {
            //java.util.Timer умирает навсегда, если задача бросила
            //необработанное исключение — гасим всё, блокировку освобождаем
            ClassConstants.setStatus(true);
            System.err.println("[Runs_Sync] cycle crashed: " + t);
            web.WebServer.STATUS.log("ERROR", "Цикл Run-файлов аварийно завершён: " + t,
                    "Run-files cycle crashed: " + t);
        }
    }

    private void testRunFiles(){
      ClassConstants.set_Runs_Sync();
             long lockId = ClassConstants.nextLockOwner();
             if (ClassConstants.RUNS_LOCK.tryLock(lockId)){
                    try {
                    utyl u = new utyl();
                    //актуальные server/port под этот цикл: если utyl при
                    //старте сменил сервер (отказ прежнего), все отправки
                    //Run-файлов пойдут на новый, а не на запомненный ранее
                    HashMap s=OptionsSync.getServer();
                    if (s!=null && s.get("IP")!=null){
                        try {
                            server=s.get("IP").toString();
                            port=Integer.parseInt(s.get("Port").toString());
                        } catch (Exception ignore) {
                        }
                    }
                    OptionsPro=u.LoadOptions(ID);
                    String MType=u.getMachineType(ID);
                    String Serial= OptionsSync.getConfig().get("serial#").toString();
                    String M_ID=u.getMachineID(ID);
                    int sentCount=0;
                        if (MType!=null & M_ID!=null){
                                if (!MType.equals("8")){
                                    Vector files = new Vector();
                                        if (MType.equals("1")){
                                            files.addElement("Current1.mdb");
                                            files.addElement("Current2.mdb");
                                            }
                                        else if (MType.equals("2")){
                                            files.addElement("TTSProduction.mdb");  
                                        }
            
                                         for (Iterator it = files.iterator(); it.hasNext();) {
                                              String path=OptionsPro.get("RunFile").toString();
                                              String file = it.next().toString();
                                              File f = new File(path+"\\"+file);
                                                if (f.exists()&f.canRead()){
                                                    LocalFileSearch search = new LocalFileSearch();
                                                    HashMap MD5=search.GetMD5String(path+"\\"+file);
                                                    if(isUpdate(MD5.get("MD5").toString(),file,M_ID)){
                                                            long Size=f.length();
                                                            byte[] fileInArray = new byte[(int)Size];
                                                            try {
                                                                FileInputStream fstream = new FileInputStream(path+"\\"+file);
                                                                fstream.read(fileInArray);
                                                                HashMap send = new HashMap();
                                                                send.put("File", fileInArray);
                                                                send.put("ID", ID);
                                                                send.put("Name", file);
                                                                send.put("M_ID", M_ID);
                                                                send.put("MD5",MD5.get("MD5").toString());
                                                                send.put("Size",MD5.get("Size").toString());
                                                                boolean send_B=sendFile(send);
                                                                  if (!send_B){
                                                                       String mes="Не удачная отправка Run file установка № "+Serial+" файл "+file;
                                                                        u.SendError(mes);  
                                                                  }
                                                                  else {
                                                                      sentCount++;
                                                                  }
                            
                                                            } 
                                                            catch (IOException ex) {
                                                                  String mes="Не удается прочитать Run file установка № "+Serial+" файл "+file;
                                                                  u.SendError(mes);
                                                                  ClassConstants.setStatus(true);
                                                                  }   
                                                    }
                    
                                                }
                                            }
            
                                        }               
        
                                    }
                                    else {
         
                                    }
                                        if (sentCount>0){
                                            u.SendLOG("Цикл синхронизации Run файлов завершен ID "+ID+" отправлено файлов "+sentCount);
                                        }
                                     ClassConstants.setStatus(true);
                                }
                                finally {
                                     //лок освобождается при любом исходе (finally
                                     //выполняется и при прокидывании исключения);
                                     //у Run-файлов свой лок — они не мешают файловому
                                     ClassConstants.RUNS_LOCK.unlock(lockId);
                                }
                                 }
                                 else {
                                     web.WebServer.STATUS.log("INFO", "Цикл Run-файлов пропущен: "
                                             + ClassConstants.RUNS_LOCK.describe(),
                                             "Run-files cycle skipped: " + ClassConstants.RUNS_LOCK.describeEn());
                                         }
       
     // System.out.println("Run Finish"); 
    }
    private boolean isUpdate(String MD5,String FileName,String M_ID){
        boolean f=false;
        HashMap temp= new HashMap();
        temp.put("MD5", MD5);
        temp.put("Name", FileName);
        temp.put("M_ID", M_ID);
        ServletCom t=  new ServletCom("isUpdateRF",server,port);
        Object g=t.SendData(temp);
        if (g!=null){
            f=(Boolean)g;
        }
        return f;
    }
    private boolean sendFile(HashMap File){
        boolean f=false;
        ServletCom t=  new ServletCom("UploadRunFile",server,port);
        Object g=t.SendData(File);
        if (g!=null){
            f=(Boolean)g;
        }
 
        return f;
    }
}
