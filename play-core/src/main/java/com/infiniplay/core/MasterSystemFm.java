package com.infiniplay.core;
/** Public Genesis Plus GX YM2413 option, chosen before the game boots. */
public enum MasterSystemFm {
 AUTO("Auto","auto"), ON("On","enabled"), OFF("Off","disabled");
 public static final String OPTION="genesis_plus_gx_ym2413";
 public final String label,value;
 MasterSystemFm(String label,String value) {this.label=label;this.value=value;}
 public static MasterSystemFm stored(String value) {
  for(var mode:values()) if(mode.value.equals(value)) return mode;
  return AUTO;
 }
}
