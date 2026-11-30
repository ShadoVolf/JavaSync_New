/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.io.File;
import java.io.FilenameFilter;


/**
 *
 * @author User
 */
public class FileMask implements FilenameFilter{
  
  String mask;
  
  FileMask(String Mask){
      mask=Mask;
    
  }
    public boolean accept(File dir, String name) {
        String f=getPointIndex(name);
       if (f.equals(mask)){
           return true;
       } 
       else {
           return false;
       }
             
    
    }
   public  String getPointIndex(String fileName){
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
