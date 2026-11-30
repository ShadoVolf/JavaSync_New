/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package javasync2;

import java.util.Comparator;

/**
 *
 * @author dima
 */
public class ColumnComparator implements Comparator<String[]> {
    private int column;

    public ColumnComparator(int column) {
        this.column = column;
    }

    @Override
    public int compare(String[] o1, String[] o2) {
        return o1[column].compareTo(o2[column]);
    }
}
