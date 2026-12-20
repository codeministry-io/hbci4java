/**********************************************************************
 *
 * This file is part of HBCI4Java.
 * Copyright (c) 2026 Franz Bettag
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 *
 **********************************************************************/

package org.kapott.hbci4java.msg;

import java.math.BigDecimal;
import java.util.Hashtable;
import java.util.List;
import java.util.Properties;

import org.junit.Assert;
import org.junit.Test;
import org.kapott.hbci.GV_Result.GVRKUms.UmsLine;
import org.kapott.hbci.GV_Result.GVRKreditkartenUmsatz;
import org.kapott.hbci.manager.HBCIKernelImpl;
import org.kapott.hbci.protocol.MSG;

/**
 * Tests fuer die Konvertierung der proprietaeren DIKKU-Umsatzfelder.
 */
public class TestGVRKreditkartenUmsatz
{
    /**
     * Prueft Datum, Vorzeichen, Originalbetrag und Beschreibung.
     */
    @Test
    public void testTransaction()
    {
        Properties data = new Properties();
        data.setProperty("tx.bookingdate","2026-05-20");
        data.setProperty("tx.valuedate","20260519");
        data.setProperty("tx.reference","test-reference");
        data.setProperty("tx.originalvalue","12.34");
        data.setProperty("tx.originalcurrency","USD");
        data.setProperty("tx.originalcreditdebit","D");
        data.setProperty("tx.value","10,50");
        data.setProperty("tx.currency","EUR");
        data.setProperty("tx.creditdebit","D");
        data.setProperty("tx.purpose","Test purchase");
        data.setProperty("tx.location","Test city");
        data.setProperty("tx.finalized","J");

        GVRKreditkartenUmsatz result = new GVRKreditkartenUmsatz();
        result.addTransaction(data,"tx");

        List<UmsLine> lines = result.getFlatData();
        Assert.assertEquals(1,lines.size());
        Assert.assertEquals(0,new BigDecimal("-10.50").compareTo(lines.get(0).value.getBigDecimalValue()));
        Assert.assertEquals(0,new BigDecimal("-12.34").compareTo(lines.get(0).orig_value.getBigDecimalValue()));
        Assert.assertEquals("test-reference",lines.get(0).customerref);
        Assert.assertEquals("Test purchase / Test city",lines.get(0).usage.get(0));
        Assert.assertTrue(lines.get(0).isCamt);
        Assert.assertEquals(0,result.getFlatDataUnbooked().size());
    }

    /**
     * Ein noch nicht abgerechneter Umsatz darf nur bei den Vormerkbuchungen erscheinen.
     */
    @Test
    public void testNotFinalized()
    {
        GVRKreditkartenUmsatz result = new GVRKreditkartenUmsatz();
        result.addTransaction(create("Pending purchase","N"),"tx");

        Assert.assertEquals(0,result.getFlatData().size());
        List<UmsLine> lines = result.getFlatDataUnbooked();
        Assert.assertEquals(1,lines.size());
        Assert.assertEquals("Pending purchase",lines.get(0).usage.get(0));
        Assert.assertEquals(0,new BigDecimal("-1.00").compareTo(lines.get(0).value.getBigDecimalValue()));
    }

    /**
     * Fehlt das Kennzeichen oder ist es unbekannt, gilt der Umsatz nicht als gebucht.
     */
    @Test
    public void testMissingOrUnknownFinalized()
    {
        GVRKreditkartenUmsatz result = new GVRKreditkartenUmsatz();
        result.addTransaction(create("No flag",null),"tx");
        result.addTransaction(create("Empty flag"," "),"tx");
        result.addTransaction(create("Unknown flag","X"),"tx");

        Assert.assertEquals(0,result.getFlatData().size());
        Assert.assertEquals(3,result.getFlatDataUnbooked().size());
    }

    /**
     * Gebuchte und vorgemerkte Umsaetze bleiben getrennt und behalten ihre Reihenfolge.
     */
    @Test
    public void testMixed()
    {
        GVRKreditkartenUmsatz result = new GVRKreditkartenUmsatz();
        result.addTransaction(create("Booked one","J"),"tx");
        result.addTransaction(create("Pending one","N"),"tx");
        result.addTransaction(create("Booked two","j"),"tx");

        List<UmsLine> booked = result.getFlatData();
        Assert.assertEquals(2,booked.size());
        Assert.assertEquals("Booked one",booked.get(0).usage.get(0));
        Assert.assertEquals("Booked two",booked.get(1).usage.get(0));

        List<UmsLine> unbooked = result.getFlatDataUnbooked();
        Assert.assertEquals(1,unbooked.size());
        Assert.assertEquals("Pending one",unbooked.get(0).usage.get(0));
    }

    /**
     * Prueft die Trennung anhand einer DIKKU-Antwort im Wire-Format mit erfundenen Daten.
     */
    @Test
    public void testResponse() throws Exception
    {
        String data =
            "HNHBK:1:3+000000000000+300+1234567890+1+1234567890:1'" +
            "HIRMG:2:2+0010::Nachricht entgegengenommen.'" +
            "HIRMS:3:2:3+0020::Auftrag ausgefuehrt.'" +
            "DIKKU:4:2:3+5555000011112222++D:30,:EUR:20260719+++" +
            "5555000011112222:20260717:20260718::10,:EUR:D:1,:10,:EUR:D:" +
            "EXAMPLE BOOKED:BERLIN::::::::J:1000000000000001:5411+" +
            "5555000011112222:20260718:20260718::20,:EUR:D:1,:20,:EUR:D:" +
            "EXAMPLE PENDING:BERLIN::::::::N:1000000000000002:5411'" +
            "HNHBS:5:1+1'";
        data = data.replace("000000000000",String.format("%012d",data.length()));

        HBCIKernelImpl kernel = new HBCIKernelImpl(null,"300");
        kernel.rawNewMsg("KreditkartenUmsatz");
        MSG msg = new MSG("CustomMsgRes",data,data.length(),kernel.getMsgGen());

        Hashtable<String,String> values = new Hashtable<String,String>();
        msg.extractValues(values);

        Properties props = new Properties();
        props.putAll(values);

        GVRKreditkartenUmsatz result = new GVRKreditkartenUmsatz();
        int count = 0;
        for (String key:values.keySet())
        {
            if (!key.endsWith(".finalized"))
                continue;
            result.addTransaction(props,key.substring(0,key.length() - ".finalized".length()));
            count++;
        }

        Assert.assertEquals(2,count);
        Assert.assertEquals(1,result.getFlatData().size());
        Assert.assertEquals("EXAMPLE BOOKED / BERLIN",result.getFlatData().get(0).usage.get(0));
        Assert.assertEquals(1,result.getFlatDataUnbooked().size());
        Assert.assertEquals("EXAMPLE PENDING / BERLIN",result.getFlatDataUnbooked().get(0).usage.get(0));
    }

    /**
     * Pflichtfelder muessen vorhanden sein.
     */
    @Test(expected=IllegalArgumentException.class)
    public void testMissingAmount()
    {
        Properties data = new Properties();
        data.setProperty("tx.bookingdate","2026-05-20");
        data.setProperty("tx.valuedate","2026-05-20");
        new GVRKreditkartenUmsatz().addTransaction(data,"tx");
    }

    /**
     * Ungueltige Kalenderdaten duerfen nicht still normalisiert werden.
     */
    @Test(expected=IllegalArgumentException.class)
    public void testInvalidDate()
    {
        Properties data = new Properties();
        data.setProperty("tx.bookingdate","2026-02-31");
        data.setProperty("tx.valuedate","2026-02-28");
        data.setProperty("tx.value","1.00");
        data.setProperty("tx.currency","EUR");
        new GVRKreditkartenUmsatz().addTransaction(data,"tx");
    }

    /**
     * Erzeugt die Daten eines erfundenen Umsatzes.
     * @param purpose der Verwendungszweck.
     * @param finalized das Kennzeichen oder NULL, wenn es fehlen soll.
     * @return die Daten des Umsatzes.
     */
    private static Properties create(String purpose, String finalized)
    {
        Properties data = new Properties();
        data.setProperty("tx.bookingdate","2026-05-20");
        data.setProperty("tx.valuedate","2026-05-20");
        data.setProperty("tx.value","1,00");
        data.setProperty("tx.currency","EUR");
        data.setProperty("tx.creditdebit","D");
        data.setProperty("tx.purpose",purpose);
        if (finalized != null)
            data.setProperty("tx.finalized",finalized);
        return data;
    }
}
