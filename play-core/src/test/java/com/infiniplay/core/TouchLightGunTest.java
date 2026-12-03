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
