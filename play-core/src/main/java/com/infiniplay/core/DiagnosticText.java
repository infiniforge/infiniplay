package com.infiniplay.core;
import java.net.URI;
import java.util.regex.*;

/** Shared sanitizing/size policy for app and emulator diagnostic text. */
public final class DiagnosticText {
 private DiagnosticText() {}
 private static final Pattern LOCATION=Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*://[^\\s\\\"<>]+",Pattern.CASE_INSENSITIVE);
 private static final Pattern SECRET=Pattern.compile("(?i)(authorization|access[_-]?token|refresh[_-]?token|password|passwd|secret|api[_-]?key)(\\s*[:=]\\s*)[^\\s,;]+(?:[ ]+[^\\s,;]+)?");
 public static String clean(String text,int maxChars) {
  if(text==null)return "";
  // Bound work before regex matching. Paths within a provider URL are not needed
  // to diagnose import: member/working filenames are recorded separately.
  text=text.substring(0,Math.min(text.length(),Math.max(0,maxChars)));
  Matcher matcher=LOCATION.matcher(text);StringBuffer out=new StringBuffer();
  while(matcher.find()) {
   String replacement="[source URI]";
   try {
    URI uri=new URI(matcher.group());String host=uri.getHost();
    if(host==null)host=uri.getRawAuthority();
    if(host!=null)host=host.substring(host.lastIndexOf('@')+1);
    replacement=uri.getScheme()+"://"+(host==null?"":host)+"/[location omitted]";
   } catch(Exception ignored) {}
   matcher.appendReplacement(out,Matcher.quoteReplacement(replacement));
  }
  matcher.appendTail(out);
  return SECRET.matcher(out.toString()).replaceAll("$1$2[redacted]").replace('\u0000','?');
 }
}
