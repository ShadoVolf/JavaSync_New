/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Timer;
import java.util.Vector;



/**
 *
 * @author dima
 */
public class syncSetupFiles extends Sync {
private int time;
    //Код НАБОРА файлов установки (machines.Setup_M_Type ?? M_Type, см.
    //utyl.getSetupType): Setup-файлы Saunders старого типа ведутся в
    //отдельном наборе 27, при этом machines.M_Type остаётся 1 (код типа
    //уходит в данные измерений — MeasureSQL/DashBoard_New). Реальный тип
    //машины (M_ID) остаётся для особых масок «8» и калибровок.
    private String Setup_ID;
    public syncSetupFiles(String ID, String Server, int ServerPort) {
        super(ID, Server, ServerPort);
        time=2;
    }

    @Override
    public void run() {
        try {
            Sync();
        } catch (Throwable t) {
            //java.util.Timer умирает навсегда, если задача бросила
            //необработанное исключение — гасим всё, блокировку освобождаем
            ClassConstants.setStatus(true);
            System.err.println("[syncSetupFiles] cycle crashed: " + t);
            web.WebServer.STATUS.log("ERROR", "Цикл файлов установки аварийно завершён: " + t,
                    "Setup files cycle crashed: " + t);
        }
    }

    private void Sync(){

        ClassConstants.set_Setup_Sync();
        long lockId = ClassConstants.nextLockOwner();
        if (!ClassConstants.SETUP_LOCK.tryLock(lockId)){
            //свой лок на тип цикла: файловый цикл продолжается, даже если
            //цикл установок затянулся или завис; повтор — не чаще раза в минуту
            web.WebServer.STATUS.logThrottled("setup-skip", "INFO", "Цикл файлов установки пропущен: "
                    + ClassConstants.SETUP_LOCK.describe());
            return;
        }
          utyl u = null;
          try {
          u = new utyl();
          OptionsPro=u.LoadOptions(ID);
          //M_ID лениво (раньше брался из конструктора Sync): кэш ClassConstants
          M_ID = u.getMachineType(ID);
          Setup_ID = u.getSetupType(ID);
          refreshServerFields();
        boolean hadFiles=false;
        LocalFileSearch find = new LocalFileSearch();
        String path=OptionsPro.get("SetupFileDirectory").toString();
        String Mask = null;
        Vector f= new Vector();
        String fileType;
        String[] Setups = new String[5];
        try {
            if (OptionsPro.get("SetupFiltr")!=null){
                if (M_ID.equals("8")){
                   Setups[0]=".+\\.MCT";
                   Setups[1]=".+\\.MDL";
                   Setups[2]=".+\\.RPT";
                   Setups[3]=".+\\.SET";
                }
                else {
                    Setups[0]=OptionsPro.get("SetupFiltr").toString();
                }
                find.RootPath=path;
               for (String Masktemp:Setups){
                   if (Masktemp!=null){
            fileType=Get_File_Type(Masktemp);
            f=testFiles(find.findSubFolders(path, Masktemp, ID));
            if (f!=null){
            if (f.size()>0 & fileType!=null){
               hadFiles=true;
               FilesRead fa = new FilesRead(path);
               WriteFiles(Add_FileType(fa.Add_FileData(f),fileType));
               fa=null;
               System.gc();
               Sync_Setup(f,fileType,path,Masktemp);
             }  }  
               }
               }
            }
            if (OptionsPro.get("TempProfileFiltr")!=null){
             FilesRead fa1 = new FilesRead(path);   
            Mask=OptionsPro.get("TempProfileFiltr").toString();
            fileType=Get_File_Type(Mask);
            f=testFiles(find.findSubFolders(path, Mask, ID));
            if (f!=null){
             if (f.size()>0 & fileType!=null){
                hadFiles=true;
                WriteFiles(Add_FileType(fa1.Add_FileData(f),fileType));
                fa1=null;
                System.gc();
                Sync_Setup(f,fileType,path,Mask);
               }
            }
            }
            SyncSetupFiles();
            
                   
        } catch (Exception ex) {
          //причина обязательна: без неё «Ошибка поиска файлов установки»
          //ничего не говорит (реальный случай — несовместимый ответ
          //TestSetupFilesServlet), и цикл выглядит просто «ничего не делающим»
          u.SendError("Ошибка поиска файлов установки ID " + ID + ": " + ex);
          web.WebServer.STATUS.log("ERROR", "Цикл установок ID " + ID + ": ошибка в разделе настроек: " + ex,
                  "Setup cycle ID " + ID + ": error in settings section: " + ex);
          ClassConstants.setStatus(true);
        }
         path=OptionsPro.get("CalibratonDirectory").toString();
          if (OptionsPro.get("CallibrationFiltr")!=null){
            Mask=OptionsPro.get("CallibrationFiltr").toString();
            LocalFileSearch find1 = new LocalFileSearch();
            find1.RootPath=path;
            try {
                Vector findCalls=find1.findSubFolders(path, Mask, ID);
                Vector CallFilesNames=GetCallFiles();
                Vector CallFilsData= new Vector();
                for (Iterator it = findCalls.iterator(); it.hasNext();) {
                       HashMap findCall= (HashMap)it.next();
                       
                    for (Iterator it1 = CallFilesNames.iterator(); it1.hasNext();) {
                       HashMap CallFilesName = (HashMap)it1.next();
                         if (findCall.get("File").toString().equals(CallFilesName.get("Name").toString())){
                           CallFilsData.addElement(findCall);
                           
                         }
                    }
                    
                }
                UploadCallFiles(CallFilsData);
            } catch (Exception ex) {
              u.SendError("Ошибка поиска файлов калибровки ID " + ID + ": " + ex);
              web.WebServer.STATUS.log("ERROR", "Цикл установок ID " + ID + ": ошибка в разделе калибровок: " + ex,
                      "Setup cycle ID " + ID + ": error in calibrations section: " + ex);
              ClassConstants.setStatus(true);
            }
            
        }
          if (hadFiles){
              // НЕ SendLOG: Log_Servlet на сервере показывает эти записи
              // в ЧАТЕ как ИНФО, а у TTS-100 файлы установки находятся
              // КАЖДЫЙ цикл — чат заспамлен «Цикл синхронизации файлов
              // установки завершен ID 47». Пишем только в локальный
              // журнал программы (web-страница /log), не на сервер.
              web.WebServer.STATUS.log("INFO",
                      "Цикл синхронизации файлов установки завершен ID " + ID,
                      "Setup files sync cycle finished ID " + ID);
          }
          }
          finally {
              //блокировка освобождается при любом исходе (finally выполняется
              //и при прокидывании исключения выше)
              ClassConstants.SETUP_LOCK.unlock(lockId);
          }

    // System.out.println("Setup Finish");
    }
   
    private void Sync_Setup(Vector f,String fileType,String path,String Mask) throws Exception{
          for (Iterator it = f.iterator(); it.hasNext();) {
                HashMap f1 = (HashMap)it.next();
                if ((Boolean)f1.get("New") || (Boolean)f1.get("Update")){
                    if ((Boolean)f1.get("Ready")){
                        FilesRead fa= new FilesRead(path);
                        utyl u = new utyl();
                        u.deleteFile(fa.createPath(f1));
                        if ((Boolean)f1.get("Update")){
                            HashMap usl = new HashMap();
                            usl.put("M_Type", Setup_ID);
                            usl.put("FileName", f1.get("File").toString());
                            usl.put("Status", "3");
                            usl.put("FileType", fileType);
                            HashMap newFile=GetFile(usl);
                            u.saveToDisk(newFile, path);
                            
                        }
                        fa=null;
                        System.gc();
                    }
                }
            }
            HashMap usl = new HashMap();
            usl.put("M_Type", Setup_ID);
            usl.put("FileType", fileType);
            usl.put("Status", "3");
            usl.put("Sort", "0");
            Vector S_Table = new Vector();
            S_Table=GetSetupTable(usl);
            if (S_Table.size()>0){
                LocalFileSearch find = new LocalFileSearch();
                find.RootPath=path;
               Vector fd= new Vector();
               fd=testFiles(find.findSubFolders(path, Mask, ID));
               find=null;
               System.gc();
               if (fd.size()>0)
                for (Iterator it = S_Table.iterator(); it.hasNext();) {
                    HashMap S_Table1 = (HashMap)it.next();
                    boolean key=true;
                   for (Iterator it1 = fd.iterator(); it1.hasNext();) {
                       HashMap f1 = (HashMap)it1.next();
                       if (S_Table1.get("MD5").toString().equals(f1.get("MD5").toString()) & S_Table1.get("FileName").toString().equals(f1.get("File").toString()) & S_Table1.get("Path").toString().equals(f1.get("Path").toString())){
                         key=false;
                         break;
                       }
                   }
                   if (key){
                      HashMap uslr = new HashMap();
                      uslr.put("ID", S_Table1.get("ID").toString());
                      HashMap updFile=GetFile(uslr);
                      if (updFile.size()>0){
                      utyl u = new utyl();
                      u.saveToDisk(updFile, path);
                      }
                   }
                }
            }
    }

    private Vector testFiles(Vector files){
        Vector result;
        ServletCom t= new ServletCom("TestSetupFilesServlet",server,port);
        result=(Vector)t.SendData(files);
        if (result==null){
            result= new Vector();
        }
        
        return result;
    }
    private boolean SyncSetupFiles(){
         boolean f;
         ServletCom t= new ServletCom("Sync_Setup_Files_Servlet",server,port);
        String res="";
        Object g=t.SendData("");
        if (g!=null){
            res=g.toString();
        }
        f = res.equals("True");
        return f;
    }
    private boolean WriteFiles(Vector data){
        boolean f;
        ServletCom t= new ServletCom("Write_Setup_Files_Servlet",server,port);
        String res="";
        Object g=t.SendData(data);
        if (g!=null){
            res=g.toString();
        }
        f = res.equals("True");
        return f;
    }
   
    private Vector Add_FileType(Vector data,String Type){
          for (Iterator it = data.iterator(); it.hasNext();) {
            HashMap data1 = (HashMap)it.next();
           data1.put("Type", Type);
            
          }
        return data;
    }
     private String Get_File_Type(String Filtr){
      ServletCom t= new ServletCom("get_File_Type",server,port);
       Object g=t.SendData(Filtr);
       String res="";
       if (g!=null){
           res=g.toString();
       }
       else {
           res="1";
       }
        return res;
    }
     private HashMap GetFile(HashMap usl){
       ServletCom t= new ServletCom("Send_Setup_File",server,port);
        HashMap res=(HashMap)t.SendData(usl);
        if (res==null){
            res= new HashMap();
        }
        return res;
     }
     private Vector GetSetupTable(HashMap usl){
        ServletCom t= new ServletCom("Get_Setup_Files_Table",server,port);
        Vector res=(Vector)t.SendData(usl);
        if (res==null){
            res=new Vector();
        }
        return res; 
     }
      private Vector GetCallFiles(){
        ServletCom t= new ServletCom("GetCalFilesNames",server,port);
        Vector res=(Vector)t.SendData(M_ID);
         if (res==null){
            res=new Vector();
        }
        return res; 
     }
      private String UploadCallFiles(Vector filesdata){
          String res="";
          if (filesdata.size()>0){
        ServletCom t= new ServletCom("Upload_Call_Files_Servlet",server,port);
        Object g=t.SendData(filesdata);
      
       if (g!=null){
           res=g.toString();
       }
          }
        return res; 
     }
}
