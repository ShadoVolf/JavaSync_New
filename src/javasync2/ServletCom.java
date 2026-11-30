package javasync2;

/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */


import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;



/**
 *
 * @author User
 */
public class ServletCom {
    private final String servlet;
    private final String Host;
    private final Integer Port;
    public ServletCom(String serv,String host,Integer port){
        servlet=serv;
        Host=host;
        Port=port;
    }
    private URLConnection getServletConnection()
		throws MalformedURLException, IOException {

		String servletpath="/Main/"+servlet;
                URL urlServlet = new URL("http",Host,Port,servletpath);
		URLConnection con = urlServlet.openConnection();

		
		con.setDoInput(true);
		con.setDoOutput(true);
		con.setUseCaches(false);
		con.setRequestProperty(
			"Content-Type",
			"application/x-java-serialized-object");

		
		return con;
	}    
         
    public  String  onSendDataStringString(String d) {
               String result;
                Object temp=SendData(d);
                if (temp!=null){
                  result=temp.toString();
                }
                else {
                    result="";
                }
          return result;
	} 
  
    public  Object  SendData(Object temp) {
                       Object result =null;
		try {
			
			URLConnection con = getServletConnection();
			OutputStream outstream = con.getOutputStream();
                         ObjectOutputStream oos = new ObjectOutputStream(outstream);
                         oos.writeObject(temp);
                         InputStream instr = con.getInputStream(); 
                         ObjectInputStream inputFromServlet = new ObjectInputStream(instr);
                         result = inputFromServlet.readObject();
		} catch (IOException ex) {
			
                       
			
		} catch (ClassNotFoundException ex) {
              
	}
     return result; 
    }
    
   
    
}
