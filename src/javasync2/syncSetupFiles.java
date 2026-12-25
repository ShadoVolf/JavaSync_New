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
        //Раздел файлов настройки: ошибки внутри (нет каталога, ошибка
        //сравнения/выгрузки) НЕ должны отменять перенос staging ниже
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
            if (f==null){
                //сравнение недоступно (ошибка ответа сервера): считаем
                //локальные файлы пустым набором — восстановление набора
                //с сервера ниже всё равно обязано выполняться
                f=new Vector();
            }
            if (f.size()>0 & fileType!=null){
               hadFiles=true;
               FilesRead fa = new FilesRead(path);
               WriteFiles(Add_FileType(fa.Add_FileData(f),fileType));
               fa=null;
               System.gc();
               Sync_Setup(f,fileType,path,Masktemp);
             }
             else if (fileType!=null){
                 //На ПК нет файлов под этой маской: раньше скачивание набора
                 //сервера не выполнялось ВООБЩЕ. Для НОВОГО набора
                 //(Setup_M_Type=27) первый цикл выгружал все локальные файлы
                 //в staging и УДАЛЯЛ их локально — установка оставалась без
                 //файлов навсегда. Восстанавливаем набор с сервера
                 Restore_Setup(fileType,path,Masktemp);
             }
               }
               }
            }
            if (OptionsPro.get("TempProfileFiltr")!=null){
             FilesRead fa1 = new FilesRead(path);
            Mask=OptionsPro.get("TempProfileFiltr").toString();
            fileType=Get_File_Type(Mask);
            f=testFiles(find.findSubFolders(path, Mask, ID));
            if (f==null){
                f=new Vector();
            }
            if (f.size()>0 & fileType!=null){
                hadFiles=true;
                WriteFiles(Add_FileType(fa1.Add_FileData(f),fileType));
                fa1=null;
                System.gc();
                Sync_Setup(f,fileType,path,Mask);
               }
               else if (fileType!=null){
                   Restore_Setup(fileType,path,Mask);
               }
            }
        } catch (Exception ex) {
          //причина обязательна: без неё «Ошибка поиска файлов установки»
          //ничего не говорит (реальный случай — несовместимый ответ
          //TestSetupFilesServlet), и цикл выглядит просто «ничего не делающим»
          u.SendError("Ошибка поиска файлов установки ID " + ID + ": " + ex);
          web.WebServer.STATUS.log("ERROR", "Цикл установок ID " + ID + ": ошибка в разделе настроек: " + ex,
                  "Setup cycle ID " + ID + ": error in settings section: " + ex);
          ClassConstants.setStatus(true);
        }
        //Перенос staging (Setup_Machine_Files_New) в основную таблицу по
        //команде администратора (Command 3/4): выполняется ВСЕГДА, в том
        //числе при ошибке в разделе выше — раньше исключение (например,
        //«Error path not found» по несуществующему каталогу настроек)
        //отменяло и этот вызов: команда «установлена, а файлы не уходят
        //в основную таблицу»
        try {
            if (!SyncSetupFiles()){
                web.WebServer.STATUS.log("ERROR",
                        "Перенос установочных файлов в основную таблицу не выполнен (сервер ответил False) — подробности в журнале ошибок сервера",
                        "Setup files staging move failed (server returned False) — see server error log");
            }
        } catch (Exception exMove) {
            web.WebServer.STATUS.log("ERROR", "Перенос установочных файлов в основную таблицу: " + exMove,
                    "Setup files staging move: " + exMove);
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
            Restore_Setup(fileType,path,Mask);
    }

    /**
     * Скачивает файлы набора сервера (Status='3' по коду Setup_ID),
     * отсутствующие на ПК. Выполняется и при ПУСТОМ локальном наборе:
     * раньше скачивание вызывалось только когда на ПК есть файлы
     * (f.size()>0 в Sync() и fd.size()>0 внутри) — после выгрузки всех
     * файлов нового набора (первый цикл Setup_M_Type=27: файлов в основной
     * таблице под кодом 27 ещё нет, все локальные отмечались New,
     * выгружались и удалялись) установка оставалась без файлов НАВСЕГДА.
     */
    private void Restore_Setup(String fileType,String path,String Mask) throws Exception{
            HashMap usl = new HashMap();
            usl.put("M_Type", Setup_ID);
            usl.put("FileType", fileType);
            usl.put("Status", "3");
            usl.put("Sort", "0");
            Vector S_Table = new Vector();
            S_Table=GetSetupTable(usl);
            if (S_Table.size()>0){
               //локальный набор: обычный поиск по диску, БЕЗ сравнения на
               //сервере (раньше fd строился вторым вызовом testFiles — при
               //недоступности сравнения скачивание не выполнялось тоже)
               Vector fd= new Vector();
               try {
                   LocalFileSearch find = new LocalFileSearch();
                   find.RootPath=path;
                   fd=find.findSubFolders(path, Mask, ID);
                   find=null;
                   System.gc();
               } catch (Exception scanEx) {
                   //каталога ещё нет (удалён вместе с файлами/создан не
                   //был) — локальный набор пуст: все файлы набора сервера
                   //будут скачаны заново (saveToDisk создаёт каталоги)
                   fd=new Vector();
               }
               Vector missing = missingServerFiles(S_Table, fd);
               for (Iterator it = missing.iterator(); it.hasNext();) {
                    HashMap miss = (HashMap)it.next();
                    HashMap uslr = new HashMap();
                    uslr.put("ID", miss.get("ID").toString());
                    HashMap updFile=GetFile(uslr);
                    if (updFile.size()>0){
                        utyl u = new utyl();
                        u.saveToDisk(updFile, path);
                    }
                }
            }
    }

    /**
     * Файлы набора сервера, отсутствующие на ПК (нет совпадения
     * FileName+Path+MD5). Битые строки набора (NULL MD5/FileName/Path)
     * пропускаются: раньше NULL MD5 в строке основной таблицы ронял цикл
     * NullPointerException — и скачивание не выполнялось вовсе.
     */
    static Vector missingServerFiles(Vector serverTable, Vector localFiles){
        Vector result = new Vector();
        for (Iterator it = serverTable.iterator(); it.hasNext();) {
            HashMap srv = (HashMap)it.next();
            if (srv.get("MD5")==null || srv.get("FileName")==null || srv.get("Path")==null){
                continue;
            }
            boolean found=false;
            for (Iterator it1 = localFiles.iterator(); it1.hasNext();) {
                HashMap loc = (HashMap)it1.next();
                if (eqStr(srv.get("MD5"), loc.get("MD5"))
                        && eqStr(srv.get("FileName"), loc.get("File"))
                        && eqStr(srv.get("Path"), loc.get("Path"))){
                    found=true;
                    break;
                }
            }
            if (!found){
                result.addElement(srv);
            }
        }
        return result;
    }

    /** Сравнение значений без NPE: оба не-null и равны. */
    static boolean eqStr(Object a, Object b){
        return a!=null && b!=null && a.toString().equals(b.toString());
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
