package com.infiniplay.core;

import static org.junit.Assert.*;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.Test;

public class ControllerPlacementTest {
  private static final Map<String, ControllerPlacement.Bounds> NES_ART = Map.of(
      "dpad", new ControllerPlacement.Bounds(89, 175, 167, 166),
      "B", new ControllerPlacement.Bounds(665, 206, 97, 97),
      "A", new ControllerPlacement.Bounds(799, 206, 96, 96),
      "select", new ControllerPlacement.Bounds(354, 228, 58, 21),
      "start", new ControllerPlacement.Bounds(466, 228, 58, 21));

  @Test public void sameScaleControlsBothAxesAndArtworkSizesInEitherOrientation() {
    for (boolean portrait : List.of(true, false)) {
      double width = portrait ? 720 : 1600;
      double height = portrait ? 1600 : 720;
      var positions = indexed(ControllerPlacement.fit(
          PadLayout.defaults(Console.NES, portrait), NES_ART, width, height, portrait, false));
      var dpad = positions.get("dpad");
      var button = positions.get("B");
      double scale = dpad.size() * Math.min(width, height) / 167;
      assertEquals((713.5 - 172.5) * scale, (button.x() - dpad.x()) * width, 1e-8);
      assertEquals((254.5 - 258) * scale, (button.y() - dpad.y()) * height, 1e-8);
      assertEquals(97 * scale, button.size() * Math.min(width, height), 1e-8);
      assertEquals(97, button.key());
    }
  }

  @Test public void dualScreenControlsAndUnmeasuredShouldersFitInFooter() {
    var reference = Map.of(
        "dpad", new ControllerPlacement.Bounds(57, 657, 132, 132),
        "A", new ControllerPlacement.Bounds(914, 676, 53, 53),
        "B", new ControllerPlacement.Bounds(858, 731, 52, 53),
        "start", new ControllerPlacement.Bounds(799, 878, 30, 30));
    for (boolean portrait : List.of(true, false)) {
      double width = portrait ? 720 : 1600;
      double height = portrait ? 1600 : 720;
      double lowerEdge = height - ControllerPlacement.footerHeight(width, height, portrait);
      var defaults = PadLayout.defaults(Console.DS, portrait);
      var controls = ControllerPlacement.fit(defaults, reference, width, height, portrait, true);
      assertEquals(indexed(defaults).keySet(), indexed(controls).keySet());
      for (var button : controls) {
        double halfSize = button.size() * Math.min(width, height) / 2;
        assertTrue(button.y() * height - halfSize >= lowerEdge);
        assertTrue(button.y() * height + halfSize <= height);
      }
    }
  }

  @Test public void profilesWithoutMeasurementsKeepTheirInputGeometry() {
    var defaults = PadLayout.defaults(Console.VIRTUALBOY, true);
    assertEquals(defaults, ControllerPlacement.fit(defaults, Map.of(), 720, 1600, true, false));
  }

  private static Map<String, PadLayout.Control> indexed(List<PadLayout.Control> controls) {
    return controls.stream().collect(Collectors.toMap(PadLayout.Control::id, Function.identity()));
  }
}
