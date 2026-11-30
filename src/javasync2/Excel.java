/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

/**
 *
 * @author dima
 */

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
public class Excel {
   /**
     * Запись в Excel файл 
     * @param dataMap
     * @param path
     * @param FileINF
     */
    public static void writeToExcel(Map dataMap, String path, HashMap FileINF) {
        //Получаем список таблиц данных
        ArrayList Tables = (ArrayList)dataMap.get("Tables");
        Iterator iterator = Tables.iterator();
        Workbook workbook = new XSSFWorkbook(); // Создаем книгу
        
        // Создание стиля ячейки для чисел
        CellStyle numberStyle = workbook.createCellStyle();
        DataFormat dataFormat = workbook.createDataFormat();
        numberStyle.setDataFormat(dataFormat.getFormat("#,##0.00")); // Формат с разделителями тысяч и двумя знаками
        double Nominal=0;
        while (iterator.hasNext()){
            String TableName = (String) iterator.next();
            org.apache.poi.ss.usermodel.Sheet sheet = workbook.createSheet(TableName);// Создаем лист
            ArrayList data_list = (ArrayList)dataMap.get(TableName);//Получаем данные таблицы
            LinkedHashMap data = (LinkedHashMap)data_list.get(0); //Берем первую строчку
            //Записываем заголовки
            Row row = sheet.createRow(0);
            int colcount=0;
            for (Object Header: data.keySet()){
                row.createCell(colcount).setCellValue(Header.toString());
                
                colcount++;
            }
            //Записываем данные
            int row_count=1;
            
            for (Object row_data:data_list){
                Row row_ex_data = sheet.createRow(row_count);
                LinkedHashMap temp = (LinkedHashMap)row_data;
                colcount=0;
                for (Object key:temp.keySet()){ 
                    if (temp.get(key)!=null){
                        if (utyl.isValidDouble(temp.get(key).toString()))
                        {
                            double value_temp = Double.parseDouble(temp.get(key).toString());
                            if (key.toString().equals("Nominal")){
                                
                                Nominal =value_temp;
                            }
                            // Создание объекта DecimalFormat
                            DecimalFormat decimalFormat = new DecimalFormat("#,##0.00");
                            //long long_temp =Math.round(value_temp*1000);
                            //value_temp =long_temp/1000;
                            String formattedString = decimalFormat.format(value_temp);
                            row_ex_data.createCell(colcount).setCellValue(formattedString);
                            row_ex_data.getCell(colcount).setCellStyle(numberStyle);
                        }
                        else {
                           row_ex_data.createCell(colcount).setCellValue(temp.get(key).toString()); 
                        }   
                    }
                    else {
                      row_ex_data.createCell(colcount).setCellValue("");  
                    }
                   colcount++; 
                }
             row_count++;
   
            }
            
        }

        try {
            String fileName;
            if (dataMap.containsKey("MSK"))
             {
                 if (Nominal>0){
                     Nominal = Nominal/1E6;
                     String Nom =String.valueOf(Nominal)+"MHz";
                     path= path+"//"+Nom+"//"+dataMap.get("MSK").toString();
                 }
                 else {
                     path= path+"//"+utyl.getDateMonthString()+"//"+dataMap.get("MSK").toString();
                 }
                
                fileName = path+"//"+dataMap.get("MeasureTypeName").toString()+"_"+utyl.getFileDate()+".xlsx";
             }
            else 
            {
                if (Nominal>0){
                     Nominal = Nominal/1E6;
                     String Nom =String.valueOf(Nominal)+"MHz";
                     path= path+"//"+Nom;
                 }
                else {
                    path= path+"//"+utyl.getDateMonthString(); 
                }
             
             fileName = path+"//"+FileINF.get("Name").toString()+"_"+utyl.getFileDate()+".xlsx";
            }
            
                File directory = new File(path); //Проверяем наличие диретории запси файлов
                 if (!directory.exists()) 
                 {
                   directory.mkdirs();  
                 }
                
            // Создание директории
                FileOutputStream outputStream = new FileOutputStream(fileName);
                workbook.write(outputStream);
                workbook.close();
        } catch (IOException e) {
        }
    }   
}
