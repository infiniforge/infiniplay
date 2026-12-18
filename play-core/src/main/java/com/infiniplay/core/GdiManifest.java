package com.infiniplay.core;
import java.util.*;
import java.util.regex.*;
/** Descriptor metadata only. All track bytes and navigation remain in InfiniSelect. */
final class GdiManifest {
  private static final Pattern TRACK=Pattern.compile("^(\\d+)\\s+(\\d+)\\s+([04])\\s+(2048|2352)\\s+(?:\"([^\"]+)\"|(\\S+))\\s+(\\d+)\\s*$");
  static String rewrite(String text,java.util.function.UnaryOperator<String> resolve) {
    references(text);
    var lines=text.replace("\ufeff","").lines().map(String::trim).filter(s->!s.isEmpty()).toList();
    var result=new StringBuilder(lines.get(0)).append('\n');
    for(int i=1;i<lines.size();i++) {
      Matcher m=TRACK.matcher(lines.get(i));m.matches();
      String ref=MediaManifest.path(m.group(5)!=null?m.group(5):m.group(6));
      String replacement=MediaManifest.path(resolve.apply(ref));
      if(replacement.contains("\""))throw new IllegalArgumentException("Invalid GDI track filename");
      result.append(m.group(1)).append(' ').append(m.group(2)).append(' ').append(m.group(3)).append(' ').append(m.group(4)).append(" \"").append(replacement).append("\" ").append(m.group(7)).append('\n');
    }
    return result.toString();
  }
  static List<String> references(String text) {
    var lines=text.replace("\ufeff","").lines().map(String::trim).filter(s->!s.isEmpty()).toList();
    if(lines.isEmpty())throw new IllegalArgumentException("Empty GDI descriptor");
    int count;
    try {count=Integer.parseInt(lines.get(0));}catch(NumberFormatException e){throw new IllegalArgumentException("Invalid GDI track count",e);}
    if(count<1 || count>99 || lines.size()!=count+1)throw new IllegalArgumentException("Invalid GDI track count");
    var refs=new ArrayList<String>();long previous=-1;
    for(int i=1;i<=count;i++) {
      Matcher m=TRACK.matcher(lines.get(i));
      if(!m.matches())throw new IllegalArgumentException("Invalid GDI track "+i);
      try {
        long lba=Long.parseLong(m.group(2)),offset=Long.parseLong(m.group(7));
        if(Integer.parseInt(m.group(1))!=i || lba<previous || offset<0 || (m.group(3).equals("0") && !m.group(4).equals("2352")))
          throw new IllegalArgumentException("Invalid GDI track geometry");
        previous=lba;
      }catch(NumberFormatException e){throw new IllegalArgumentException("Invalid GDI track address",e);}
      refs.add(MediaManifest.path(m.group(5)!=null?m.group(5):m.group(6)));
    }
    return List.copyOf(refs);
  }
}
