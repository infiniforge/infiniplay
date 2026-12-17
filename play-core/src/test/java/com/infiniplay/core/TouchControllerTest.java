package com.infiniplay.core;

import static com.infiniplay.core.TouchController.Mode.*;
import static com.infiniplay.core.TouchController.Curve.*;
import static org.junit.Assert.*;

import com.infiniplay.core.TouchController.ButtonState;
import com.infiniplay.core.TouchController.Point;
import com.infiniplay.core.TouchController.Settings;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class TouchControllerTest {
  private static final PadLayout.Control PAD =
      new PadLayout.Control("dpad", "D-pad", PadLayout.Kind.DPAD, 0, 0, .2, .8, .2);
  private static final PadLayout.Control STICK =
      new PadLayout.Control("stick", "Analog", PadLayout.Kind.STICK, 1, 0, .3, .8, .2);
  private static final PadLayout.Control A =
      new PadLayout.Control("A", "A", PadLayout.Kind.BUTTON, 96, 0, .8, .8, .1);
  private static final PadLayout.Control B =
      new PadLayout.Control("B", "B", PadLayout.Kind.BUTTON, 97, 0, .9, .8, .1);

  private record ButtonEvent(int key, ButtonState state, boolean cancelTap) {}
  private record DirectionEvent(int pointer, String id, Point displacement) {}

  private static final class Trace implements TouchController.Output {
    final List<ButtonEvent> buttons = new ArrayList<>();
    final List<DirectionEvent> directions = new ArrayList<>();
    int resets;

    @Override public void button(int slot, int key, ButtonState state, boolean cancelTap) {
      buttons.add(new ButtonEvent(key, state, cancelTap));
    }

    @Override public void direction(int pointer, PadLayout.Control control, Point displacement) {
      directions.add(new DirectionEvent(pointer, control.id(), displacement));
    }

    @Override public void reset() { resets++; }

    DirectionEvent direction() { return directions.get(directions.size() - 1); }
    ButtonEvent button() { return buttons.get(buttons.size() - 1); }
  }

  private final Trace output = new Trace();
  private final TouchController control = new TouchController(output);

  private void fluid() {
    control.configure(new Settings(FLUID, false, 0, 200, LINEAR));
  }

  private void down(int id, PadLayout.Control button, float x, float y) {
    control.begin(id, id, button, new Point(x, y), new Point(20, 70), 40, 40, 16);
  }

  private void swipe(int id, PadLayout.Control button, float dx, float dy) {
    down(id, button, 70, 75);
    control.move(id, new Point(70 + dx, 75 + dy));
    control.end(id, new Point(70 + dx, 75 + dy));
  }

  @Test public void normalUsesExistingControlsAndSimulationOnlyClaimsDigitalPads() {
    assertFalse(control.manages(PAD));
    assertFalse(control.manages(A));
    assertFalse(control.manages(STICK));
    control.configure(new Settings(NORMAL, true, 0, 100, LINEAR));
    assertTrue(control.manages(PAD));
    assertFalse(control.manages(A));
    assertFalse(control.manages(STICK));
    down(1, PAD, 40, 50);
    assertNull(control.floatingOrigin("dpad"));
    assertEquals(new Point(.5f, -.5f), output.direction().displacement());
  }

  @Test public void floatingOriginIsNeutralUntilMovementAndSupportsIndependentDiagonalAxes() {
    fluid();
    down(1, PAD, 13, 95);
    assertEquals(new Point(13, 95), control.floatingOrigin("dpad"));
    assertEquals(new Point(0, 0), output.direction().displacement());
    control.move(1, new Point(23, 75));
    assertEquals(new Point(.5f, -1f), output.direction().displacement());
    control.end(1, new Point(23, 75));
    assertEquals(new Point(0, 0), output.direction().displacement());
    assertNull(control.floatingOrigin("dpad"));
  }

  @Test public void deadZoneSensitivityAndCurveAreAppliedToNativeStickDisplacement() {
    control.configure(new Settings(FLUID, true, 20, 100, SOFT));
    down(1, STICK, 20, 40);
    control.move(1, new Point(26, 40));
    assertEquals(0f, output.direction().displacement().x(), 0f);
    control.move(1, new Point(44, 80));
    assertEquals(.25f, output.direction().displacement().x(), 1e-6);
    assertEquals(1f, output.direction().displacement().y(), 0f);
    assertTrue(control.hasAnalogPointer());
  }

  @Test public void tapStartsOnDownAndAnAmbiguousDiagonalDoesNotChangeButtonSettings() {
    fluid();
    down(4, A, 70, 75);
    assertEquals(new ButtonEvent(96, new ButtonState(true, false, 0), false), output.button());
    control.move(4, new Point(94, 99));
    assertEquals(1, output.buttons.size());
    control.end(4, new Point(94, 99));
    assertEquals(new ButtonEvent(96, new ButtonState(false, false, 0), false), output.button());
  }

  @Test public void steeringAndTwoButtonGesturesKeepSeparatePointerOwnership() {
    fluid();
    down(1, PAD, 20, 40);
    down(2, A, 70, 75);
    down(3, B, 85, 75);
    down(4, PAD, 25, 40);
    control.move(4, new Point(90, 90));
    assertEquals(1, output.directions.size());
    control.move(1, new Point(26, 48));
    control.move(2, new Point(70, 96));
    control.move(3, new Point(110, 75));
    assertEquals(.3f, output.direction().displacement().x(), 1e-6);
    assertEquals(.4f, output.direction().displacement().y(), 1e-6);
    assertEquals(new ButtonState(false, true, 0), control.button("A"));
    assertEquals(new ButtonState(false, false, 4), control.button("B"));
    assertTrue(output.button().cancelTap());
    control.end(2, new Point(110, 75)); // Already latched. A later horizontal move is ignored.
    assertEquals(new ButtonState(false, true, 0), control.button("A"));
  }

  @Test public void autoPressAndFireRateAdjustIndependently() {
    fluid();
    swipe(1, A, 24, 0);
    swipe(2, A, 24, 0);
    swipe(3, B, 24, 0);
    assertEquals(8, control.button("A").rate());
    assertEquals(4, control.button("B").rate());
    swipe(4, A, 0, 24);
    assertEquals(new ButtonState(false, true, 8), control.button("A"));
    swipe(5, A, 24, 0);
    swipe(6, A, 24, 0);
    assertEquals(new ButtonState(false, true, 12), control.button("A"));
    swipe(7, A, 0, -24);
    assertEquals(new ButtonState(false, false, 12), control.button("A"));
    swipe(8, A, 0, 24);
    for (int finger = 9; finger < 12; finger++) swipe(finger, A, -24, 0);
    assertEquals(new ButtonState(false, true, 0), control.button("A"));
    swipe(12, A, 0, -24);
    swipe(13, B, -24, 0);
    assertFalse(control.hasPersistentButtons());
  }

  @Test public void releaseCoordinatesCanRecognizeASwipeAndTwoFingersShareAButton() {
    fluid();
    down(1, A, 70, 75);
    down(2, A, 72, 75);
    control.end(1, new Point(70, 75));
    assertTrue(control.button("A").held());
    control.end(2, new Point(72, 97));
    assertEquals(new ButtonState(false, true, 0), control.button("A"));
  }

  @Test public void changingModeOrClearingForDisconnectLeavesNoInputOrGestureBehind() {
    fluid();
    swipe(1, A, 0, 24);
    swipe(2, B, 24, 0);
    down(3, STICK, 30, 50);
    control.move(3, new Point(50, 50));
    down(4, A, 80, 80);
    control.configure(new Settings(NORMAL, true, 12, 200, QUICK));
    assertEquals(2, output.resets);
    assertEquals(new Point(0, 0), output.direction().displacement());
    assertEquals(new ButtonState(false, false, 0), control.button("A"));
    assertEquals(new ButtonState(false, false, 0), control.button("B"));
    assertTrue(control.settings().analogSimulation());
    control.end(4, new Point(80, 110));
    assertFalse(control.hasPersistentButtons());
    down(5, PAD, 22, 70);
    control.clear();
    assertEquals(3, output.resets);
    assertEquals(new Point(0, 0), output.direction().displacement());
  }
}
