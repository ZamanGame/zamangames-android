package com.sanasoftware.zamangames;
import org.junit.Test;
import static org.junit.Assert.*;
import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.*;
import java.io.*;

public class PlayerPrefsTest {
  SharedPreferences prefs(Map<String,Object> disk) {
    final Map<String,Object> memory = new HashMap<>(disk);
    return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(p,m,a)-> {
      String n=m.getName();
      if(n.equals("getAll")) return new HashMap<>(memory);
      if(n.equals("contains")) return memory.containsKey(a[0]);
      if(n.startsWith("get")) return memory.getOrDefault(a[0],a[1]);
      if(n.equals("edit")) {
        Map<String,Object> pending=new HashMap<>();Set<String> removed=new HashSet<>();
        return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(ep,em,ea)-> {
          String en=em.getName();
          if(en.startsWith("put")) {pending.put((String)ea[0],ea[1]);return ep;}
          if(en.equals("remove")){removed.add((String)ea[0]);return ep;}
          if(en.equals("commit")||en.equals("apply")) {for(String k:removed)memory.remove(k);memory.putAll(pending);disk.clear();disk.putAll(memory);return en.equals("commit")?true:null;}
          return ep;
        });
      }
      return null;
    });
  }
  @Test public void restartKeepsOverridesDespiteStaleMainRewrite() throws Exception {
    Map<String,Object> legacyDisk=new HashMap<>();legacyDisk.put("quality","high");legacyDisk.put("padswap_ps2",true);legacyDisk.put("padlay_ps2_l","custom-layout");
    SharedPreferences main=prefs(legacyDisk);Map<String,Object> ownDisk=new HashMap<>();SharedPreferences own=prefs(ownDisk);
    PlayerPrefs.initialize(own,main,PlayerPrefs.snapshot(main));
    own.edit().putBoolean("noprof_game",true).putBoolean("batt_game",true).putString("padmode_ps2","both").putString("gq_game","low").apply();
    main.edit().putString("recent","updated").putString("quality","balanced").apply();
    // Disk round-trip and new preference instances represent player process death/restart.
    File f=File.createTempFile("player-restart", ".bin");
    try(ObjectOutputStream o=new ObjectOutputStream(new FileOutputStream(f))){o.writeObject(ownDisk);}
    Map<String,Object> restored;
    try(ObjectInputStream i=new ObjectInputStream(new FileInputStream(f))){restored=(Map<String,Object>)i.readObject();}finally{f.delete();}
    SharedPreferences next=prefs(restored);PlayerPrefs.initialize(next,prefs(legacyDisk),PlayerPrefs.snapshot(main));
    assertTrue(next.getBoolean("noprof_game",false));assertTrue(next.getBoolean("batt_game",false));assertEquals("both",next.getString("padmode_ps2",""));assertEquals("low",next.getString("gq_game",""));assertEquals("custom-layout",next.getString("padlay_ps2_l",""));assertTrue(next.getBoolean("padswap_ps2",false));assertEquals("balanced",next.getString("quality",""));
    assertFalse(legacyDisk.containsKey("noprof_game"));
  }
}
