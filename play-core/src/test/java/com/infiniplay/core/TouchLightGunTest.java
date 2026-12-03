package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class TouchLightGunTest {
 @Test public void gunProfilesUseTheirCorePortsAndSubclasses() {
   assertEquals(260,TouchLightGun.choices(Console.MASTERSYSTEM).get(1).device());
   assertEquals(0,TouchLightGun.choices(Console.MASTERSYSTEM).get(1).port());
   assertEquals(258,TouchLightGun.choices(Console.NES).get(1).device());
   assertEquals(516,TouchLightGun.choices(Console.MEGADRIVE).get(1).device());
   assertEquals(260,TouchLightGun.choices(Console.SNES).get(1).device());
   assertEquals(1,TouchLightGun.choices(Console.SNES).get(1).port());
   assertEquals(1,TouchLightGun.choices(Console.DS).size());
 }
 @Test public void supportedProfilesMatchTheActualCoreCatalogue() {
   for(var core:CoreCatalog.ALL) {
     boolean expected=java.util.Set.of("sms","genesis_plus_gx","snes9x2010","fceumm").contains(core.id());
     assertEquals(core.id(),expected,TouchLightGun.supported(core.system(),core.id()));
   }
 }
 @Test public void automaticRecommendationsAndManualOverridesStayDistinct() {
   assertEquals(TouchLightGun.OFF,TouchLightGun.resolve(Console.NES,TouchLightGun.AUTO,0));
   assertEquals("Zapper",TouchLightGun.resolve(Console.NES,TouchLightGun.AUTO,(1<<16)|258).label());
   assertEquals(0,TouchLightGun.resolve(Console.NES,TouchLightGun.AUTO,258).port());
   assertEquals("Menacer",TouchLightGun.resolve(Console.MEGADRIVE,TouchLightGun.AUTO,(1<<16)|516).label());
   assertEquals("Justifier",TouchLightGun.resolve(Console.SNES,TouchLightGun.AUTO,(1<<16)|516).label());
   assertEquals(TouchLightGun.OFF,TouchLightGun.resolve(Console.SNES,0,(1<<16)|260));
   assertEquals("Justifier",TouchLightGun.resolve(Console.SNES,2,(1<<16)|260).label());
   assertEquals(TouchLightGun.OFF,TouchLightGun.resolve(Console.SNES,TouchLightGun.AUTO,(3<<16)|260));
   assertEquals(TouchLightGun.OFF,TouchLightGun.resolve(Console.MASTERSYSTEM,TouchLightGun.AUTO,772));
   assertEquals(TouchLightGun.OFF,TouchLightGun.resolve(Console.NES,99,(1<<16)|258));
 }
 @Test public void aimIsRelativeToRenderedImageNotWindowBorders() {
   var r=new ScreenLayout.Rect(100,50,900,650);
   assertArrayEquals(new double[]{.5,.5},TouchLightGun.aim(r,500,350,false),.00001);
   assertArrayEquals(new double[]{-1,-1},TouchLightGun.aim(r,20,350,false),0);
   assertArrayEquals(new double[]{0,0},TouchLightGun.aim(r,100,50,false),0);
   assertArrayEquals(new double[]{1,1},TouchLightGun.aim(r,900,650,false),0);
 }
 @Test public void eitherStereoEyeMapsToTheSameNativeAim() {
   var r=new ScreenLayout.Rect(0,0,800,300);
   assertArrayEquals(new double[]{.5,.5},TouchLightGun.aim(r,200,150,true),.00001);
   assertArrayEquals(new double[]{.5,.5},TouchLightGun.aim(r,600,150,true),.00001);
 }
}
