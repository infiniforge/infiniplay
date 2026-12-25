package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class Chip8TimingTest {
  private byte[] header(int target) {
    return new byte[]{0x12,0x0a,'I','F','A','R','M','8',1,(byte)target};
  }
  @Test public void infiniFarmUsesSupportedClockAcrossJaxeProfiles() {
    for(var id:List.of("jaxe","jaxe_schip","jaxe_xo")) for(int target=0;target<3;target++) {
      var options=CoreSettings.forContent(id,header(target));
      assertEquals("50000",options.get(CoreSettings.CHIP8_CPU_FREQUENCY));
      for(var entry:CoreSettings.defaults(id).entrySet()) assertEquals(entry.getValue(),options.get(entry.getKey()));
    }
  }
  @Test public void ordinaryProgramsKeepTheirCoreDefaults() {
    for(var id:List.of("jaxe","jaxe_schip","jaxe_xo")) {
      assertEquals(CoreSettings.defaults(id),CoreSettings.forContent(id,new byte[]{0x12,0x00}));
      assertEquals(CoreSettings.defaults(id),CoreSettings.forContent(id,null));
      var h=header(0);h[8]=2;
      assertEquals(CoreSettings.defaults(id),CoreSettings.forContent(id,h));
      assertEquals(CoreSettings.defaults(id),CoreSettings.forContent(id,header(3)));
    }
    assertEquals(CoreSettings.defaults("quicknes"),CoreSettings.forContent("quicknes",header(0)));
  }
  @Test public void markerRequiresAnEntryJumpAndCompletePrefix() {
    var h=header(0);h[0]=0;
    assertTrue(CoreSettings.forContent("jaxe",h).isEmpty());
    assertTrue(CoreSettings.forContent("jaxe",Arrays.copyOf(header(0),9)).isEmpty());
    h=header(0);h[4]='X';assertTrue(CoreSettings.forContent("jaxe",h).isEmpty());
  }
}
