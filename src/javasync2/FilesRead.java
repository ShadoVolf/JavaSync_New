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
        public  String createPath(HashMap data){
        String result = "";
        StringBuilder builder = new StringBuilder();
        builder.append(Path);
        if (!data.get("Path").equals("...")){
            builder.append("\\").append(data.get("Path").toString());
        }
        builder.append("\\").append(data.get("File").toString());
        result=builder.toString();
        return result;
    }
}
