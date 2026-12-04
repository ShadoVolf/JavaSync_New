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
public abstract class Sync extends TimerTask {
    protected String ID;
    protected String server;
    protected int port;
    protected HashMap OptionsPro;
    protected String M_ID;
    protected HashMap FileInf;

    protected Sync(String ID, String Server, int ServerPort) {
        this.ID = ID;
        utyl u = new utyl();

        HashMap s = OptionsSync.getServer();
        server = s.get("IP").toString();
        port = Integer.valueOf(s.get("Port").toString());
        OptionsPro = u.LoadOptions(ID);
        M_ID = u.getMachineType(ID);
    }

    /**
     * Sends data map to named servlet. Safely handles null / non-Boolean responses.
     */
    protected boolean sendFile(HashMap File, String Servlet) {
        boolean f = false;
        try {
            ServletCom t = new ServletCom(Servlet, server, port);
            Object resp = t.SendData(File);
            if (resp == null) {
                System.err.println("[Sync.sendFile] null response from servlet " + Servlet);
                return false;
            }
            if (resp instanceof Boolean) {
                f = (Boolean) resp;
            } else if (resp instanceof String) {
                f = "True".equalsIgnoreCase((String) resp) || "true".equals(resp);
            } else if (resp instanceof HashMap) {
                Object st = ((HashMap) resp).get("Status");
                if (st != null) {
                    f = "True".equalsIgnoreCase(st.toString()) || Boolean.TRUE.equals(st);
                }
            } else {
                System.err.println("[Sync.sendFile] unexpected type from " + Servlet + ": " + resp.getClass().getName());
            }
        } catch (Exception ex) {
            System.err.println("[Sync.sendFile] error: " + ex.getMessage());
            ex.printStackTrace(System.err);
            f = false;
        }
        return f;
    }

}
