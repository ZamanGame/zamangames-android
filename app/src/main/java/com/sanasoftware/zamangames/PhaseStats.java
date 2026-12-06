package com.sanasoftware.zamangames;
import java.util.*;
import java.util.regex.*;
/** Window totals from the core, not GPU timings or pixel-unique frames. */
final class PhaseStats {
 static String display(String line) {
  Map<String,Long> m=new HashMap<>(); Matcher p=Pattern.compile("([a-z_0-9]+)=([0-9]+)").matcher(line);
  while(p.find()) try {m.put(p.group(1),Long.parseLong(p.group(2)));}catch(NumberFormatException ignored){}
  long n=m.getOrDefault("runs",0L); if(n<=0) return "مستني قياس Play...";
  return String.format(Locale.US,"متوسط كل run (ms)\nEE/VU %.1f | GS %.1f | انتظار %.1f\nrun الكلي %.1fms | yield %d\nنافذة %.1fs: run %d | عرض %d\nVBlank %d | dirty %d\nالأزمنة متداخلة، مش زمن GPU",m.getOrDefault("ee_vu_us",0L)/1000.0/n,m.getOrDefault("gs_us",0L)/1000.0/n,m.getOrDefault("wait_us",0L)/1000.0/n,m.getOrDefault("run_us",0L)/1000.0/n,m.getOrDefault("yields",0L),m.getOrDefault("wall_us",0L)/1000000.0,n,m.getOrDefault("present",0L),m.getOrDefault("vblank",0L),m.getOrDefault("dirty",0L));
 }
}
