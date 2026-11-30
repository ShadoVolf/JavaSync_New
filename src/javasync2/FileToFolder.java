/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 *
 * @author dima
 */
/**
 * Получает записанный в БД файл по его идентиыфикатору
 * @author dima
 */
public class FileToFolder {
    /**
     * Получает файл для записи на стороне установке
     * @param FileInf - информация по файлу
     * @param ID - ид программы
     * @param server - url сервера
     * @param port  порт сервера
     * @return  HashMap  Tables - arraylist с именами таблиц / данные по названием таблиц/ MSK -Опциально/ MeasureType - Опциально
     */
    public HashMap GetFile(HashMap FileInf,String ID, String server, int port){
      HashMap result = new HashMap();  
      HashMap data = new HashMap();
      data.put("INF", FileInf);
      data.put("ID", ID);
       ServletCom t=  new ServletCom("GetWriteFilesData",server,port);
      Object temp=t.SendData(data);
      result =(HashMap)temp;    

      return result;
   
    }
   /**
    * Записывает исходные файлы в указанную директорию
     * @param FileName - Имя основного файла
     * @param ReportFileName - имя отчет если есть
    * @param dataMap  - данные 
     * @param path  - основная директория
     * @param Sourcepath - директория нахождения файлов
    */ 
    public void FileToFolder(String FileName, String ReportFileName, Map dataMap, String path, String Sourcepath){
        double Nominal=0;
        String LocalPath;
        ArrayList Tables = (ArrayList)dataMap.get("Tables");
        Iterator iterator = Tables.iterator();
        while (iterator.hasNext()){
            String TableName = (String) iterator.next();
            ArrayList data_list = (ArrayList)dataMap.get(TableName);//Получаем данные таблицы
            LinkedHashMap data = (LinkedHashMap)data_list.get(0); //Берем первую строчку
            
            if (data.containsKey("Nominal")) // Получаем номинал в Мгц
            {
                if (data.get("Nominal")!=null)
                {
                  String nom = data.get("Nominal").toString();
                  if (utyl.isValidDouble(nom)){
                      Nominal = Double.parseDouble(nom);
                  }
                }
                
            }  
            
        }
        
            if (dataMap.containsKey("MSK"))
             {
                 if (Nominal>0){
                     Nominal = Nominal/1E6;
                     String Nom =String.valueOf(Nominal)+"MHz";
                     LocalPath= path+"//"+Nom+"//"+dataMap.get("MSK").toString();
                 }
                 else {
                     LocalPath= path+"//"+utyl.getDateMonthString()+"//"+dataMap.get("MSK").toString();
                 }
                
             }
            else 
            {
                if (Nominal>0){
                     Nominal = Nominal/1E6;
                     String Nom =String.valueOf(Nominal)+"MHz";
                     LocalPath= path+"//"+Nom;
                 }
                else {
                    LocalPath= path+"//"+utyl.getDateMonthString(); 
                }
            }
            
                File directory = new File(path); //Проверяем наличие диретории запси файлов
                 if (!directory.exists()) 
                 {
                   directory.mkdirs();  
                 }
                
        File file = new File(Sourcepath+"\\"+FileName);
        if (file.exists()){
            try { 
                copyFile(Sourcepath+"\\"+FileName, LocalPath);
                  if (ReportFileName!=null){
                        file = new File(Sourcepath+"\\"+ReportFileName);
                        if (file.exists()){
                           copyFile(Sourcepath+"\\"+ReportFileName, LocalPath); 
                        }
                  }
            } catch (IOException ex) {
                Logger.getLogger(FileToFolder.class.getName()).log(Level.SEVERE, null, ex);
            }
        }
      
               

        
    }
 // Метод для копирования файла
    public static void copyFile(String sourceFilePath, String destinationDirectory) 
            throws IOException {
        File sourceFile = new File(sourceFilePath);
        File destinationFile = new File(destinationDirectory, sourceFile.getName());
         if (!destinationFile.exists())
         {
          // Создание директории, если она не существует
            destinationFile.getParentFile().mkdirs();

        // Копирование файла с помощью байтовых потоков                
            FileInputStream in = new FileInputStream(sourceFile);
            FileOutputStream out = new FileOutputStream(destinationFile);
            byte[] buffer = new byte[1024];
            int length;
            while ((length = in.read(buffer)) > 0) {
                out.write(buffer, 0, length);
            }   
         }

        
    } 
}
