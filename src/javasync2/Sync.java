/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.util.HashMap;
import java.util.TimerTask;

/**
 *
 * @author dima
 */
public abstract class Sync extends TimerTask{
    protected String ID;
    protected String server;
    protected int port;
    protected HashMap OptionsPro;
    protected String M_ID;
    protected HashMap FileInf;
    protected Sync (String ID, String Server, int ServerPort){
         this.ID=ID;
         utyl u = new utyl();

        HashMap s=OptionsSync.getServer();
        server=s.get("IP").toString();
        port=Integer.valueOf(s.get("Port").toString());
        OptionsPro=u.LoadOptions(ID);
       M_ID=u.getMachineType(ID);
    }
    
    
   protected boolean sendFile(HashMap File,String Servlet){
        boolean f;
        ServletCom t=  new ServletCom(Servlet,server,port);
        f=(Boolean)t.SendData(File);
        return f;
    }
    
}
