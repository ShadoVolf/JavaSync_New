/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;
import java.io.File;
import java.io.FilenameFilter;
import java.util.regex.*;
/**
 *
 * @author User
 */
public class FileNameFilter implements FilenameFilter {
  private Pattern p = null;
  private Matcher m = null;
  String mask;
  
  FileNameFilter(String Mask){
      mask=Mask;
    p = Pattern.compile(Mask,Pattern.CASE_INSENSITIVE);
  }
    
 
    public boolean accept(File dir, String name) {
        m = p.matcher(name);
                         if(m.matches()) {
                                          return true;
                                         }
                         else {
                           return false; 
                                        } 
    }
    
}
