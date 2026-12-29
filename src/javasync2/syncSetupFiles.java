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
        //Тип настроек, которые загружаем: код набора файлов установки
        //Setup_M_Type — в журнал web и консоль при каждом цикле (троттлинг
        //1/мин): сразу видно, КАКОЙ набор сравнивается и скачивается —
        //диагностика «сервер ведёт набор 27, а клиент сравнивает набор 1»
        //без доступа к БД. Значение также уходит на страницу «Обзор»
        web.WebServer.STATUS.setupType = Setup_ID == null ? "" : Setup_ID;
        web.WebServer.STATUS.logThrottled("setup-type", "INFO",
                "Цикл файлов установки: тип настроек Setup_M_Type=" + Setup_ID
                + " (ID " + ID + "), каталог " + path);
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
            //скан локальных файлов НЕ ОТМЕНЯЕТ раздел: при ошибке скана
            //(например, «Error path not found» — каталог настроек на ПК ещё
            //не создан/удалён) локальный набор считается ПУСТЫМ и цикл
            //доходит до Restore_Setup — файлы, перенесённые командой
            //администратора в основную таблицу, должны попасть на диск
            //и без каталога (сохранение создаёт каталог само)
            Vector scanned = scanLocalFiles(find, path, Masktemp, ID);
            //видимость скана в сокращённом журнале и консоли: сколько файлов
            //найдено по маске — при большом объёме записи видно, что цикл
            //жив и чем занят (раньше вся диагностика была только в полном
            //журнале, и цикл выглядел «зависшим без лога»)
            web.WebServer.STATUS.logThrottled("setup-scan-" + Masktemp, "INFO",
                    "Цикл файлов установки ID " + ID + ": скан " + path
                    + " (маска " + Masktemp + ") → найдено " + scanned.size() + " файл(ов)");
            f=testFiles(scanned);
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
            Vector scannedTp = scanLocalFiles(find, path, Mask, ID);
            web.WebServer.STATUS.logThrottled("setup-scan-" + Mask, "INFO",
                    "Цикл файлов установки ID " + ID + ": скан " + path
                    + " (маска " + Mask + ") → найдено " + scannedTp.size() + " файл(ов)");
            f=testFiles(scannedTp);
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
                            //строка набора без данных (NULL BLOB) раньше
                            //роняла saveToDisk NPE и отменяла остаток раздела
                            if (newFile.get("File")!=null){
                                u.saveToDisk(newFile, path);
                                setupLog("Send_Setup_File: обновление " + f1.get("File")
                                        + " → " + ((byte[])newFile.get("File")).length
                                        + " байт, записан на диск");
                            }
                            else {
                                setupLog("Send_Setup_File: обновление " + f1.get("File")
                                        + " → файл не получен"
                                        + (newFile.get("Error") != null
                                            ? " — ОШИБКА СЕРВЕРА: " + newFile.get("Error")
                                            : " (строка набора без данных BLOB или пустой ответ)"));
                            }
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
            if (S_Table==null){
                //сервер не ответил/вернул ошибку обработки (GetSetupTable
                //записал причину в журнал): восстановление переносится на
                //следующий цикл — НЕ то же самое, что «0 строк»
                setupLog("Restore_Setup: набор " + Setup_ID + " не запрошен (ошибка сервера/нет связи)");
                return;
            }
            if (S_Table.size()==0){
                //Строгий запрос (M_Type+FileType+Status='3') пуст — а набор в
                //БД есть («в основной таблице файлы есть, на диск не пишутся»).
                //FileType — код МАСКИ этого клиента (get_File_Type); строки,
                //вставленные в набор вручную или выгруженные с другой маской,
                //под него не попадают. Повтор БЕЗ фильтра FileType: набор
                //определяется КОДОМ (M_Type=Setup_ID), конкретные файлы и так
                //сопоставляются по FileName+Path+MD5 (missingServerFiles)
                HashMap uslAll = new HashMap();
                uslAll.put("M_Type", Setup_ID);
                uslAll.put("Status", "3");
                uslAll.put("Sort", "0");
                S_Table=GetSetupTable(uslAll);
                if (S_Table==null){
                    setupLog("Restore_Setup: повторный запрос набора " + Setup_ID + " не выполнен (ошибка сервера/нет связи)");
                    return;
                }
                if (S_Table.size()>0){
                    setupLog("Restore_Setup: строгий запрос (FileType=" + fileType
                            + ") не дал строк, без FileType найдено " + S_Table.size()
                            + " — код FileType строк набора не совпадает с кодом маски; набор докачивается без фильтра FileType");
                    web.WebServer.STATUS.log("WARN",
                            "Файлы набора " + Setup_ID + ": выборка по FileType=" + fileType
                                    + " не дала строк, набор докачивается без фильтра FileType ("
                                    + S_Table.size() + " строк) — коды типа файла строк набора не совпадают с кодом маски (страница «Файлы набора»)",
                            "Setup set " + Setup_ID + ": FileType=" + fileType + " filter returned no rows, set is restored without FileType filter ("
                                    + S_Table.size() + " rows) — row FileType codes do not match mask code");
                }
            }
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
               setupLog("Restore_Setup: набор " + Setup_ID + " — строк набора "
                       + S_Table.size() + ", на ПК есть " + fd.size()
                       + ", недостающих " + missing.size());
               int restored=0;
               for (Iterator it = missing.iterator(); it.hasNext();) {
                    HashMap miss = (HashMap)it.next();
                    if (miss.get("ID")==null){
                        //строка без ID не скачивается: NPE здесь отменял
                        //скачивание ОСТАЛЬНЫХ файлов набора
                        continue;
                    }
                    HashMap uslr = new HashMap();
                    uslr.put("ID", miss.get("ID").toString());
                    HashMap updFile=GetFile(uslr);
                    //строка набора без данных (NULL BLOB) раньше роняла
                    //saveToDisk NPE и отменяла скачивание остальных файлов
                    if (updFile.size()>0 && updFile.get("File")!=null){
                        utyl u = new utyl();
                        u.saveToDisk(updFile, path);
                        restored++;
                        setupLog("Send_Setup_File: " + miss.get("FileName")
                                + " (Path=" + miss.get("Path") + ", ID=" + miss.get("ID")
                                + ") → " + ((byte[])updFile.get("File")).length
                                + " байт, записан на диск");
                    }
                    else {
                        setupLog("Send_Setup_File: ID=" + miss.get("ID")
                                + " (" + miss.get("FileName") + ") → файл не получен"
                                + (updFile.get("Error") != null
                                    ? " — ОШИБКА СЕРВЕРА: " + updFile.get("Error")
                                    : updFile.size()>0 ? " (строка набора без данных BLOB)" : " (пустой ответ сервера)"));
                    }
                }
               if (restored>0){
                   web.WebServer.STATUS.log("INFO",
                           "Восстановление набора файлов установки (код набора " + Setup_ID
                                   + "): записано на диск " + restored + " из "
                                   + missing.size() + " недостающих, ID " + ID,
                           "Setup files set restore (set " + Setup_ID + "): wrote "
                                   + restored + " of " + missing.size()
                                   + " missing file(s) to disk, ID " + ID);
               }
            }
    }

    /**
     * Локальный набор файлов под маской: скан диска БЕЗ исключения наружу.
     *
     * Раньше исключение скана (например, «Error path not found» — каталог
     * SetupFileDirectory на ПК не создан или удалён) уходило в общий catch
     * раздела настроек и ОТМЕНЯЛО Restore_Setup: файлы, перенесённые
     * командой администратора в основную таблицу (набор Setup_M_Type=27,
     * W2200(72739)), оставались в БД и никогда не попадали на диск —
     * «в основной таблице есть, на диск не пишутся». Теперь при ошибке
     * скана локальный набор считается ПУСТЫМ: цикл доходит до
     * Restore_Setup и скачивает набор сервера, а недостающий каталог
     * создаёт само сохранение (saveToDisk → createPath → mkdirs).
     */
    static Vector scanLocalFiles(LocalFileSearch find,String path,String Mask,String ID){
        try {
            Vector found=find.findSubFolders(path, Mask, ID);
            if (found==null){
                return new Vector();
            }
            return found;
        } catch (Exception scanEx) {
            web.WebServer.STATUS.logThrottled("setup-scan", "ERROR",
                    "Ошибка скана локальных файлов установки по маске " + Mask + " ID " + ID
                            + ": " + scanEx + " — локальный набор считается пустым, набор сервера будет записан на диск");
            return new Vector();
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
        ServletCom t= new ServletCom("TestSetupFilesServlet",server,port);
        Object g=t.SendDataRead(files);
        Vector result;
        if (g instanceof Vector){
            result=(Vector)g;
            setupLog("TestSetupFilesServlet: отправлено " + files.size()
                    + " локальных файл(ов) → сравнение вернуло " + result.size());
        }
        else if (g instanceof String){
            //сервер вернул маркер ошибки обработки (раньше — пустой ответ)
            result= new Vector();
            setupLog("TestSetupFilesServlet: отправлено " + files.size()
                    + " локальных файл(ов) — ОШИБКА СЕРВЕРА: " + g.toString().substring(6)
                    + " — сравнение недоступно, выгрузка отменяется");
        }
        else {
            result= new Vector();
            setupLog("TestSetupFilesServlet: отправлено " + files.size()
                    + " локальных файл(ов) — сервер не ответил даже на повтор"
                    + " — сравнение недоступно, выгрузка отменяется");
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
        setupLog("Sync_Setup_Files_Servlet (перенос staging в основную таблицу по команде) → "
                + (res.startsWith("ERROR:") ? "ОШИБКА СЕРВЕРА: " + res.substring(6) : res));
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
        setupLog("Write_Setup_Files_Servlet: выгрузка " + data.size() + " файл(ов) → "
                + (res.startsWith("ERROR:") ? "ОШИБКА СЕРВЕРА: " + res.substring(6) : res));
        return f;
    }
   
    private Vector Add_FileType(Vector data,String Type){
          for (Iterator it = data.iterator(); it.hasNext();) {
            HashMap data1 = (HashMap)it.next();
           data1.put("Type", Type);
            
          }
        return data;
    }
    /**
     * Подробный лог запросов синхронизации файлов настройки: параметры и
     * результат КАЖДОГО запроса к серверу (маска → код типа, счётчики
     * сравнения, параметры выборки набора, скачивание файла) пишутся в
     * полный журнал web (страница /log при включённом «полном журнале»)
     * и в консоль. Диагностика «в базе файлы есть, на диск не пишются»:
     * сразу видно, какой запрос и какой фильтр (код набора/Status/FileType)
     * вернул 0 строк.
     */
    private void setupLog(String message){
        web.WebServer.STATUS.logVerbose("SETUP", message);
    }

    /**
     * ВСЕ строки набора сервера по коду набора — БЕЗ фильтров Status и
     * FileType (для web-страницы «Файлы набора», web.WebSetupFiles): страница
     * показывает и неактивные строки (Status &lt;&gt; '3'), которые
     * автоскачивание не затрагивает, и строки с чужим кодом FileType.
     *
     * @return строки набора; null — сервер не ответил или вернул ошибку
     * обработки (вызывающий код показывает причину, а не пустой список)
     */
    public static Vector listServerSet(String server,int port,String setupId){
        HashMap usl = new HashMap();
        usl.put("M_Type", setupId);
        usl.put("Sort", "0");
        ServletCom t= new ServletCom("Get_Setup_Files_Table",server,port);
        Object g=t.SendDataRead(usl);
        if (g instanceof Vector){
            return (Vector)g;
        }
        if (g instanceof String){
            System.err.println("[syncSetupFiles] Get_Setup_Files_Table — ОШИБКА СЕРВЕРА: "
                    + g.toString().substring(6));
        }
        return null;
    }

    /**
     * Данные файла строки набора (Send_Setup_File по ID строки): HashMap
     * {File — BLOB, FileName, Path}. Пустой HashMap — файла нет (строка без
     * данных/нет связи); ключ "Error" — явная ошибка обработки сервером.
     */
    public static HashMap downloadServerFile(String server,int port,String rowId){
        HashMap usl = new HashMap();
        usl.put("ID", rowId);
        ServletCom t= new ServletCom("Send_Setup_File",server,port);
        Object g=t.SendDataRead(usl);
        if (g instanceof HashMap){
            return (HashMap)g;
        }
        HashMap res= new HashMap();
        if (g instanceof String){
            res.put("Error", g.toString().substring(6));
        }
        return res;
    }

     private String Get_File_Type(String Filtr){
      ServletCom t= new ServletCom("get_File_Type",server,port);
       Object g=t.SendDataRead(Filtr);
       String res="";
       if (g==null){
           //сервер не ответил даже на повтор: прежний fallback — код 1
           setupLog("get_File_Type: маска \"" + Filtr + "\" — сервер не ответил (дважды), fallback код 1");
           res="1";
       }
       else if (g.toString().startsWith("ERROR:")){
           //сервер вернул ЯВНУЮ ошибку обработки (раньше приходил пустой
           //ответ и причина была неизвестна): код типа не получен —
           //fallback 1, причина видна в журнале
           setupLog("get_File_Type: маска \"" + Filtr + "\" — ОШИБКА СЕРВЕРА: "
                   + g.toString().substring(6) + " — fallback код 1");
           res="1";
       }
       else {
           res=g.toString();
           setupLog("get_File_Type: маска \"" + Filtr + "\" → код " + res);
       }
        return res;
    }
     private HashMap GetFile(HashMap usl){
       ServletCom t= new ServletCom("Send_Setup_File",server,port);
        Object g=t.SendDataRead(usl);
        if (g instanceof HashMap){
            return (HashMap)g;
        }
        HashMap res= new HashMap();
        if (g instanceof String){
            //сервер вернул маркер ошибки обработки (раньше — пустой ответ);
            //сохраняем текст ошибки для журнала вызывающего кода
            res.put("Error", g.toString().substring(6));
        }
        return res;
     }
     private Vector GetSetupTable(HashMap usl){
        ServletCom t= new ServletCom("Get_Setup_Files_Table",server,port);
        String params = "M_Type=" + usl.get("M_Type")
                + (usl.get("FileType") != null ? ", FileType=" + usl.get("FileType") : "")
                + (usl.get("Status") != null ? ", Status=" + usl.get("Status") : "");
        Object g=t.SendDataRead(usl);
        if (g==null){
            setupLog("Get_Setup_Files_Table: " + params
                    + " — сервер не ответил даже на повтор, набор не запрашивается");
            return null;
        }
        if (g instanceof String){
            setupLog("Get_Setup_Files_Table: " + params
                    + " — ОШИБКА СЕРВЕРА: " + g.toString().substring(6)
                    + " — набор не запрашивается");
            return null;
        }
        Vector res=(Vector)g;
        setupLog("Get_Setup_Files_Table: " + params
                + " → строк: " + res.size()
                + (res.size()==0
                    ? " — скачивать нечего (код набора/Status='3'/FileType строк набора — см. страницу «Файлы набора»)"
                    : ""));
        return res;
     }
      private Vector GetCallFiles(){
        ServletCom t= new ServletCom("GetCalFilesNames",server,port);
        Vector res= new Vector();
        Object g=t.SendData(M_ID);
        if (g instanceof Vector){
            res=(Vector)g;
        }
        else if (g instanceof String){
            //маркер ошибки обработки от сервера (раньше — пустой ответ)
            web.WebServer.STATUS.logThrottled("calfiles-error", "ERROR",
                    "GetCalFilesNames: ОШИБКА СЕРВЕРА: " + g.toString().substring(6)
                            + " — список файлов вызова недоступен");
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
