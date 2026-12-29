/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Vector;

/**
 *
 * @author dima
 */
public class FilesRead {
      private  final String Path;
        FilesRead(String path){
            Path=path;
        }
        public Vector Add_FileData(Vector data) throws FileNotFoundException, IOException{
        for (Iterator it = data.iterator(); it.hasNext();) {
            HashMap data1 = (HashMap)it.next();
            if ((Boolean)data1.get("New")||(Boolean)data1.get("Update")){
               String FilePath=createPath(data1);
               File file = new File(FilePath);
                long Size=file.length();
                byte[] fileInArray = new byte[(int)Size];
                    FileInputStream fstream = new FileInputStream(FilePath);
                    fstream.read(fileInArray);
                    fstream.close();
                    fstream=null;
                    data1.put("FileData", fileInArray);
            }
        }
        System.gc();
        return data;
    }
        /**
         * Полный путь локального файла выгрузки: корень + под-папки Path.
         * «...» (пусто/NULL) — файл в корне каталога набора; под-папки бывают
         * вложенными («Sub1\Sub2»). Путь строится с разделителем текущей ОС:
         * раньше был жёсткий "\" — на не-Windows путь превращался в имя файла.
         */
        public  String createPath(HashMap data){
        String result = "";
        StringBuilder builder = new StringBuilder();
        if (Path != null){
            builder.append(Path);
        }
        Object rowPath = data.get("Path");
        if (rowPath != null){
            //под-папки: «/» и «\» приводятся к разделителю ОС (только в
            //Path строки набора, корень не трогаем)
            String sub = rowPath.toString().replace('/', File.separatorChar)
                    .replace('\\', File.separatorChar).trim();
            if (sub.length() > 0 && !sub.equals("...")){
                if (builder.length() > 0){
                    char last = builder.charAt(builder.length() - 1);
                    if (last != '/' && last != '\\'){
                        builder.append(File.separator);
                    }
                }
                builder.append(sub);
            }
        }
        builder.append(File.separator).append(data.get("File").toString());
        result=builder.toString();
        return result;
    }
}
