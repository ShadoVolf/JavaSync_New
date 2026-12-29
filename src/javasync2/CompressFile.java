/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;
import java.io.*;
import java.util.zip.*;

public class CompressFile {
    static final int BUFFER = 2048;
    private final String path;
    private final String pathZip;
    CompressFile(String path_a,String pathZip_a) {
        path=path_a;
        pathZip=pathZip_a;   
         File folder = new File(pathZip);
              if (!folder.exists()){
                folder.mkdirs();
            }
}
  
 
    private  boolean  addMask(String mask){
        boolean f1=false;
        try {
           BufferedInputStream origin;

           String fullPath=utyl.joinPath(pathZip, mask+".zip");
           File test = new File(fullPath);
           if (test.exists()){
             fullPath=utyl.joinPath(pathZip, mask+"_"+utyl.getFileDate()+".zip");
           }
           FileOutputStream dest = new  FileOutputStream(fullPath);
           ZipOutputStream out = new ZipOutputStream(new
           BufferedOutputStream(dest));
         byte data[] = new byte[BUFFER];
         File f = new File(path);
         String files[] = f.list(new FileMask(mask));

            for (String file : files) {
                FileInputStream fi = new FileInputStream(utyl.joinPath(path, file));
                origin = new
                      BufferedInputStream(fi, BUFFER);
                ZipEntry entry = new ZipEntry(file);
                out.putNextEntry(entry);
                int count;
                while((count = origin.read(data, 0,
                        BUFFER)) != -1) {
                    out.write(data, 0, count);
                }   origin.close();
                fi.close();
            }
           f1=true; 
         out.close();
         dest.close();
         
      } catch(Exception e) {
         
      }
         return f1;
    }
 
      private  boolean  deleteFileMask(String mask){
          boolean f1= false;
         File f = new File(path);
         String files[] = f.list(new FileMask(mask));
         if (files == null) {
             //каталог недоступен — раньше NPE молча убивал поток таймера
             System.err.println("[CompressFile] directory not accessible: " + path);
             return false;
         }
         boolean allDeleted = true;
        for (String file : files) {
            File g = new File(utyl.joinPath(path, file));
            if (!g.delete() && g.exists()) {
                allDeleted = false;
                System.err.println("[CompressFile] file is locked, not deleted: " + utyl.joinPath(path, file));
            }
        }
        //честный результат: true, только если было что удалять и всё
        //удаилось (раньше true возвращалось даже когда не удалено ничего)
        f1 = files.length > 0 && allDeleted;
        return f1;

    }
      
      public  boolean deteleFile(String FileName){
          boolean f= false;
          String mask=getPointIndex(FileName);
          f=deleteFileMask(mask);
          return f;
      }


     public  boolean  moveFileMask(String filename){
         String mask=getPointIndex(filename);
         boolean f=false;
         boolean f1=addMask(mask);
        boolean f2=deleteFileMask(mask);
        if (f1&f2){
            f=true;
        }
        return f;
    } 

   
   private String getPointIndex(String fileName){
      int k=0;
      String name;
       for (int i=0; i<fileName.length(); i++){
          if (fileName.substring(i, i+1).equals(".")){
              k=i;
              break;
            }
      }
       name=fileName.substring(0, k);
       
       
      return name;
   }

 
}
