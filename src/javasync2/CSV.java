/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 *
 * @author dima
 */
public class CSV {
    /**
     * Записывавет массив в CSV файл
     * @param Data 
     * @param FileName 
     */
  public static void write(ArrayList Data, String FileName) {
       
        // Запись в CSV-файл
        try  {
            // Заголовок CSV-файла
            FileWriter fileWriter = new FileWriter(FileName, false);
            HashMap temp = (HashMap)Data.get(0);
            for (Object entry : temp.keySet()) {
                String key =entry.toString();
                fileWriter.append(key);
                fileWriter.append("\t"); // Разделитель табуляции
            }
            fileWriter.append("\n");

            // Запись данных
            for (Iterator it = Data.iterator(); it.hasNext();) {
                HashMap<String, String> row = (HashMap<String, String>) it.next();
                for (Map.Entry<String, String> entry : row.entrySet()) {
                    fileWriter.append(entry.getValue());
                    fileWriter.append("\t"); // Разделитель табуляции
                }
                fileWriter.append("\n");
            }
            fileWriter.flush();
            fileWriter.close();
        } catch (IOException e) {
            System.out.println("Ошибка при записи в файл: " + e.getMessage());
        }
    }
/**
 * Считывает файл настроек
 * @param FileName
 * @return 
 */
public static ArrayList readOptions(String FileName){
    ArrayList data_new = new ArrayList();
    File up = new File(FileName);
           if (up.exists()){
                BufferedReader br = null;
         try {
             br = new BufferedReader(new FileReader(FileName)); //Читаем файл для обновления
              List data = new ArrayList();
                    String line;
                 // Проход по каждой строке файла
                       while ((line = br.readLine()) != null) {
                         // Разделение строки по табуляции
                            String[] values = line.split("\t");
                             data.add(values);
                        }
               br.close();
                      String[] Headers = (String[])data.get(0); //Получаем заголовки таблицы
                      HashMap Head = new HashMap();
                      for (int i=0; i< Headers.length; i++){
                          if (Headers[i].equals("Parametr")){
                              Head.put("Parametr", i);
                          }
                          else if(Headers[i].equals("Value")){
                              Head.put("Value", i);
                          }
                      }
                      data.remove(0);
                      
                       Iterator it = data.iterator();
                       while (it.hasNext()){                  // Преобразуем массиив в HashMap
                           String[] tem =(String[])it.next();
                           HashMap temp = new HashMap();
                           int Head_Line = Integer.parseInt(Head.get("Parametr").toString());
                           temp.put("Parametr", tem[Head_Line]);
                           Head_Line = Integer.parseInt(Head.get("Value").toString());
                           temp.put("Value", tem[Head_Line]);
                           data_new.add(temp);
                       }
         } catch (FileNotFoundException ex) {
             Logger.getLogger(CSV.class.getName()).log(Level.SEVERE, null, ex);
         } catch (IOException ex) {
            Logger.getLogger(CSV.class.getName()).log(Level.SEVERE, null, ex);
        }
                   
         }  
           return data_new;
     }
}
