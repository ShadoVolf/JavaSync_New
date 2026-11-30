/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Vector;
import org.apache.commons.codec.digest.DigestUtils;



/**
 *
 * @author User
 */
public class LocalFileSearch {
 public String RootPath="";
     public  Vector findall(String path,String Mask,String ID)
            throws Exception {
         Vector result= new Vector();
        if(path == null || Mask == null) {
          
            throw new Exception("Error not enought parameters");
        }
        
        File topDirectory = new File(path);
        if(!topDirectory.exists()) {
            
            throw new Exception("Error path not found");
        }
          String[] list = topDirectory.list(new FileNameFilter(Mask) {});
    
        for (String list1 : list) {
           
           boolean isw=isFileWrite(list1,path);
           if (isw){
           HashMap op=GetMD5String(path+"\\"+list1);
           
           HashMap temp = new HashMap();
           temp.put("File", list1);
           temp.put("MD5", op.get("MD5").toString());
           temp.put("Size", op.get("Size").toString());
           temp.put("Ready", isw);
           temp.put("ID", ID);
           Date crd = new Date();
           temp.put("Date", crd.toString());
           temp.put("Path", path);
           
           result.addElement(temp);
           }
        } 
          
            return result;
    } 
    private String getRPath(String Path,String Root){
        String result = "";
         String[] subPath=Path.split("\\\\");
         String[] subRoot=Root.split("\\\\");
         for (int i=0;i<subPath.length;i++){
             if (i<subRoot.length){
                 if (!subPath[i].equals(subRoot[i])){
                     result=result+subPath[i]+"\\";
                 }
             }
             else if (!subPath[i].equals("")){
                result=result+subPath[i]+"\\"; 
             }
         }
         if (result.length()>1){
         result=result.substring(0,result.length()-1);
         }
         if (result.length()==0){
             result="...";
         }
        return result;
    } 
    private Vector ChangePath(Vector data){
         for (Iterator it = data.iterator(); it.hasNext();) {
             HashMap data1 = (HashMap)it.next();
             data1.put("Path", getRPath(data1.get("Path").toString(),RootPath));
         }
        return data;
    }
     
   public Vector findSubFolders (String path,String Mask,String ID) throws Exception{
       Vector result = new Vector();
       if(path == null || Mask == null) {
            throw new Exception("Error not enought parameters");
        }
        
        File topDirectory = new File(path);
        if(!topDirectory.exists()) {
            throw new Exception("Error path not found");
        }
        result = ChangePath(findall(path,Mask,ID));
        File[] files = topDirectory.listFiles();
        for (File f:files){
            if (f.isDirectory()){
                Vector rr=findSubFolders(f.getAbsolutePath(),Mask,ID);
                result.addAll(rr);
                if (rr.isEmpty()){
                    f.delete();
                }
            }
        }
       
       return result;
   }
    

 
 public  boolean isFileWrite(String fileName,String Path){
     File f= new File(Path+"\\"+fileName);
      boolean fb = false;
        try {
            FileInputStream fi = new 
                     FileInputStream(Path+"\\"+fileName);
                     fb=true;
                     fi.close();
                     fi=null;
                     System.gc();
            
        } catch (Exception ex) {
               fb=false;
            
        }
      
        return fb;
 } 


 public  Vector isNew(Vector Files,String ServerIP,Integer ServerPort){
      Vector result;       
     ServletCom t= new ServletCom("isNew",ServerIP,ServerPort);
     Object res=t.SendData(Files);
     result=(Vector)res;
     return result;
 }
 public HashMap GetMD5String(String pathToFile)
{
    HashMap dat = new HashMap();
    try
    {
        File f = new File(pathToFile);
        if (f.exists())
        { 
            dat.put("Size", String.valueOf(f.length()));
            InputStream is = new FileInputStream(f);
            String md5=DigestUtils.md5Hex(is);
            dat.put("MD5",md5);
            is.close();
        }
       
    }
    catch (Exception e)
    {
        
    }
    return dat;
}
 
}
  
    
    
