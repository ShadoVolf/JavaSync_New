/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;


import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Vector;


public class SyncFiles extends Sync{

    /** Признак первого запуска цикла - для вывода тайминга начала поиска */
    private static boolean FirstRun=true;

    public SyncFiles(String ID, String Server, int ServerPort) {
        super(ID, Server, ServerPort);
    }
    @Override

    public void run() {
       //Кнопка «Синхронизировать сейчас» из web-интерфейса: пропускаем ожидание
       if (WebHooks.consumeSyncNow()){
           System.out.println();
           System.out.print("\u001B[33mSync now requested from web interface");
           syncFiles();
           return;
       }
      syncFiles();  
    }

   private void  syncFiles(){
     ClassConstants.set_Sync_Sync();
     web.WebServer.STATUS.markCycleStart();
      if (ClassConstants.getStatus()){
       String path=OptionsPro.get("RunFileDirectory").toString();
      String serverFolder=OptionsPro.get("ServerFileDirectory").toString(); 
          ClassConstants.setStatus(false);
           utyl u= new utyl();
          LocalFileSearch search = new LocalFileSearch();
          u.setStatus(ID);
          int sentCount=0;
          int errorCount=0;
          if (utyl.isXP()){
              System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
             System.out.println("Synchronization started.....         Search"); 
          }
          else {
             System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
             System.out.print("\u001B[32mSynchronization started.....\u001B[33mSearch"); 
          }
          
         if (FirstRun){
             FirstRun=false;
             JavaSync2.TimingLog("Начало поиска локальных файлов");
         }
     try {
         Vector files=search.findall(path,OptionsPro.get("Filtr").toString(),ID);
         boolean testrun = false;
         if  (OptionsSync.getConfig().get("Equipment").toString().equals("KH7700")){
            testrun = utyl.PrintWindowsNames("Chamber");
                if (testrun){
                    if (utyl.isXP()){
                        System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
                        System.out.println("Waiting for end temperature run...");
                    }
                    else {
                      System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
                      System.out.print("\u001B[34mWaiting for end temperature run...");  
                    }
                    
                }
         }  
         LinkedHashMap Config = OptionsSync.getConfig();
  //Если установка KH2200 удаляем из рассмотрения файлы содержащие лог процесса
  Vector Files_new = new Vector();
  ArrayList RPT_Files = new ArrayList();
          if (Config.get("Equipment").toString().equals("KH2200")){
                for (Object rowFile:files){
                    HashMap tempFile =(HashMap)rowFile;
                    if (!tempFile.get("File").toString().contains("RPT")){
                        Files_new.add(rowFile);                         // Если файл не файл отчета добавляем его в списое синхронизации
                    }
                    else {
                        RPT_Files.add(rowFile);             //Иначе добавляем его в список файлов отчета
                    }
                }
                if (Files_new.isEmpty()){                         // Если список файлов данных пустой то остальные файлы удаляем
                    for (Object tempRow:files){
                        HashMap tempRow_H =(HashMap)tempRow;
                        File temp = new File(path+"\\"+tempRow_H.get("File").toString());
                            if (temp.exists()){
                                temp.delete();
                            }
                    }
                }
              files =  Files_new;//Записываем список файлов после модификации
            }
           
  //*******************************************************************************************************  
         if (files.size()>0 & !testrun){   
         Vector testFiles=search.isNew(files,server, port);
         if (Config.get("Equipment").toString().equals("KH2200")){ // Если установка 2200 то проверяем наличие для каждого файла замера файла RPT и его доступность для чтения
             Vector testFiles_Clear= new Vector();
                 for (Object fil: testFiles){
                    HashMap tem_fil = (HashMap)fil;
                    String Measure_Name="";
                     if (tem_fil.get("FileName").toString().contains("PRE"))
                      {
                          Measure_Name =tem_fil.get("FileName").toString().substring(0, tem_fil.get("FileName").toString().length()-8);
                         
                      } else {
                         Measure_Name =tem_fil.get("FileName").toString().substring(0, tem_fil.get("FileName").toString().length()-4);
                         
                      }  
                     Iterator rpt_it = RPT_Files.iterator();
                     while (rpt_it.hasNext()){    // Если список файлов RPT содержаит название текущего замера то добавляем его в спиок
                         HashMap rpt_file_h = (HashMap)rpt_it.next();
                         if (rpt_file_h.get("File").toString().contains(Measure_Name)){
                             File filed = new File(path+"\\"+rpt_file_h.get("File").toString());
                             if (filed.canWrite()){
                                testFiles_Clear.add(tem_fil);
                             } 
                         }
                     }
                }
            testFiles = testFiles_Clear;   
         }
         
        if (testFiles!=null){
          for (Iterator it = testFiles.iterator(); it.hasNext();) {
              HashMap testFile =(HashMap) it.next();
              
               if ((Boolean)testFile.get("New")){
                   File filed = new File(path+"\\"+testFile.get("FileName").toString());
                   
                       if (search.isFileWrite(testFile.get("FileName").toString(), path)){
                      System.out.println(); 
                      if (utyl.isXP()){
                          System.out.print(utyl.getDateTimeString());
                          System.out.print("File  "+testFile.get("FileName").toString());
                      }
                      else {
                         System.out.print("\u001B[31m"+utyl.getDateTimeString()); 
                         System.out.print("File  "+testFile.get("FileName").toString());
                      }
                           
                      
                   long Size=filed.length();
                   byte[] fileInArray = new byte[(int)Size];
                   FileInputStream f = new FileInputStream(path+"\\"+testFile.get("FileName").toString());
                   f.read(fileInArray);
                   String ReportName = null;
                   String ter_temp = null;
                    if (Config.get("Equipment").toString().equals("KH2200")) //Если у нас kH2200 добавляем в отправку файл RPT
                    {
                         //Определяем имя файла
                      if (testFile.get("FileName").toString().contains("PRE"))
                      {
                          ter_temp =testFile.get("FileName").toString().substring(0, testFile.get("FileName").toString().length()-8);
                         ReportName = ter_temp+"-RPT.csv";
                      } else {
                         ter_temp =testFile.get("FileName").toString().substring(0, testFile.get("FileName").toString().length()-4);
                         ReportName = ter_temp+"-RPT.csv";
                      }  
                      File reportFile = new File(path+"\\"+ReportName);
                      if (reportFile.exists())
                      {
                         long SizeReport=reportFile.length(); //Если файл существует добавляем его в отправку
                         byte[] fileInArrayReport = new byte[(int)SizeReport];
                         FileInputStream f1 = new FileInputStream(path+"\\"+ReportName);
                         f1.read(fileInArrayReport); 
                        testFile.put("ReportFile",fileInArrayReport);
                      }
                      
                    }
                   testFile.put("File",fileInArray);
                   testFile.put("ID", ID);
                   f.close();
                   System.out.print("  Send to Server ...");
                    if (dbWrite(testFile)){
                         sentCount++;
                         web.WebServer.STATUS.markFile(testFile.get("FileName").toString(), true);
                         if (utyl.isXP()){
                             System.out.print("Complete "); 
                         }
                         else 
                         {
                             System.out.print("\u001B[32mComplete ");
                         }
                         HashMap data = null;
                      if (OptionsPro.containsKey("MeasureFilesDirectory")){ //Выкладывает обработанный файл в директорию
                          System.out.print(" Write File to Folder ");
                          FileToFolder fil =  new FileToFolder();
                          data = fil.GetFile(FileInf,ID, server, port); // Получаем файл
                          Excel.writeToExcel(data,OptionsPro.get("MeasureFilesDirectory").toString(), FileInf); //Записываем его в Excel
                          if (utyl.isXP()){
                             System.out.print("Complete "); 
                         }
                         else 
                         {
                             System.out.print("\u001B[32mComplete ");
                         }
                      }
                      if (OptionsPro.containsKey("OriginalFilesDirectory")) //Выкладывает оригиналы в директорию
                      {
                          FileToFolder ft = new FileToFolder();
                          if (!OptionsPro.containsKey("MeasureFilesDirectory"))
                          {
                           data = ft.GetFile(FileInf,ID, server, port); // Получаем файл   
                          }
                          
                          ft.FileToFolder(testFile.get("FileName").toString(), ReportName, data, OptionsPro.get("OriginalFilesDirectory").toString(), path);
                      }
                      
                      System.out.print("  Send to Archive ...");  
                        CompressFile z= new CompressFile(path,OptionsPro.get("ArchiveLocalDirectory").toString());
                        if (z.moveFileMask(testFile.get("FileName").toString())){
                            if (utyl.isXP())
                            {
                                System.out.print("  Complete");  
                            }
                            else 
                            {
                               System.out.print("  \u001B[32mComplete"); 
                            }
                        }
                        else {
                          System.err.print("  Error send to archive");    
                        }
                        System.out.println();
                    }
                    else {
                     u.SendError("Ошибка записи на сервер "+testFile.get("FileName").toString());    
                     errorCount++;
                     web.WebServer.STATUS.markFile(testFile.get("FileName").toString(), false);
                     if (utyl.isXP())
                     {
                     System.err.print("  Error send to Server ");    
                     }  
                     else 
                     {
                      System.err.print("  \u001B[31mError send to Server ");   
                     }

                     //Локальный файл НЕ удаляется: при ложном сбое (сервер уже
                     //записал файл, но ответ опоздал - read timeout 180 c) файл
                     //будет удалён штатно в следующем цикле как "старый" по
                     //совпадению MD5; при истинном сбое - переотправлен
                     System.out.println();
                    }
                   }
                   else {
                    u.SendError("Файл не доступен для чтения "+testFile.get("FileName").toString());   
                   }
               }
               else {
                CompressFile z= new CompressFile(path,OptionsPro.get("ArchiveLocalDirectory").toString());
                System.gc();
                 if (z.deteleFile(testFile.get("FileName").toString())){
                         u.deleteFileFromServer(testFile, serverFolder);
                         u.deleteFileMask(testFile.get("FileName").toString(), path);
                         System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
                         System.out.print(Color.RED_BOLD);
                         System.out.print("File "+testFile.get("FileName").toString()+"  deleted as old"); 
                         System.out.print(Color.RESET);
                         System.out.println();
                    }
                   
               }
              
          }
       }
         }
          
           if (testrun){
          System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
          System.out.print("                                                         ");
          System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
          System.out.print("\u001B[34mWaiting for end temperature"+ConsoleColors.BLUE_BOLD+ "  RUN...");
          System.out.print(ConsoleColors.RESET);
         }
           else {
          System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
          System.out.print("                                                         ");
          System.out.print("\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b\b");
          System.out.print("\u001B[32mSynchronization started.....\u001B[33m WAIT  ");   
           }
          
         if (sentCount>0 || errorCount>0){
             u.SendLOG("Цикл синхронизации файлов завершен ID "+ID+" отправлено файлов "+sentCount+" ошибок "+errorCount);
         }
         web.WebServer.STATUS.markCycleEnd(sentCount, errorCount);
     } catch (Exception ex) {
       u.SendError("Ошибка сканирования локальных файлов ID" +ID);
       web.WebServer.STATUS.log("ERROR", "Ошибка сканирования локальных файлов ID " + ID);
       ClassConstants.setStatus(true); 
     } 
     ClassConstants.setStatus(true);
      } 
   }

   /**
    * Sends file payload to WriteFile servlet.
    * Accepts both legacy String "True"/"False" and HashMap with key "Status"
    * (server fixed to send HashMap; old servers may still send String).
    */
   private boolean dbWrite(HashMap data){
       ServletCom t = new ServletCom("WriteFile", server, port);
       Object temp = t.SendData(data);
       String result = "";
       if (temp == null) {
           System.err.println("[SyncFiles.dbWrite] null response from WriteFile (network/timeout/server error)");
           return false;
       }
       try {
           if (temp instanceof HashMap) {
               FileInf = (HashMap) temp;
               Object st = FileInf.get("Status");
               if (st != null) {
                   result = st.toString();
               }
           } else if (temp instanceof String) {
               // compatibility with server that still returns plain String
               result = (String) temp;
           } else if (temp instanceof Boolean) {
               return Boolean.TRUE.equals(temp);
           } else {
               System.err.println("[SyncFiles.dbWrite] unexpected response type: " + temp.getClass().getName());
               result = String.valueOf(temp);
           }
       } catch (Exception ex) {
           System.err.println("[SyncFiles.dbWrite] parse error: " + ex.getMessage());
           ex.printStackTrace(System.err);
           return false;
       }
       return "True".equalsIgnoreCase(result) || "true".equals(result);
   }
  
    
}
