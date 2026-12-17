package com.infiniplay.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Fits the measured button bounds with a single scale and translation. */
public final class ControllerPlacement {
  private ControllerPlacement() {}

  public record Bounds(double x, double y, double width, double height) {
    public double right() { return x + width; }
    public double bottom() { return y + height; }
    public double centerX() { return x + width / 2; }
    public double centerY() { return y + height / 2; }
  }

  public static double footerHeight(double width, double height, boolean portrait) {
    return Math.min(.42 * width, (portrait ? .28 : .40) * height);
  }

  public static List<PadLayout.Control> fit(List<PadLayout.Control> defaults,
      Map<String, Bounds> surfaces, double width, double height, boolean portrait, boolean dual) {
    List<PadLayout.Control> measured = defaults.stream()
        .filter(control -> surfaces.containsKey(control.id())).toList();
    if (measured.isEmpty() || width <= 0 || height <= 0) return defaults;

    var bounds = measured.stream().map(control -> surfaces.get(control.id())).toList();
    double left = bounds.stream().mapToDouble(Bounds::x).min().orElseThrow();
    double top = bounds.stream().mapToDouble(Bounds::y).min().orElseThrow();
    double right = bounds.stream().mapToDouble(Bounds::right).max().orElseThrow();
    double bottom = bounds.stream().mapToDouble(Bounds::bottom).max().orElseThrow();
    double shortEdge = Math.min(width, height);
    double padding = .04 * shortEdge;
    List<PadLayout.Control> extras = defaults.stream()
        .filter(control -> !surfaces.containsKey(control.id()))
        .sorted(Comparator.comparingDouble(PadLayout.Control::x)).toList();
    double rowHeight = extras.isEmpty() ? 0 : shortEdge * .10;
    double areaHeight = dual ? footerHeight(width, height, portrait) : height * (portrait ? .48 : .66);
    double scale = Math.min((width - 2 * padding) / (right - left),
        (areaHeight - 2 * padding - rowHeight) / (bottom - top));
    double artLeft = (width - (right - left) * scale) / 2;
    double artTop = height - padding - rowHeight - (bottom - top) * scale;
    var result = new ArrayList<PadLayout.Control>(defaults.size());
    for (var control : measured) {
      Bounds box = surfaces.get(control.id());
      result.add(control.move((artLeft + (box.centerX() - left) * scale) / width,
          (artTop + (box.centerY() - top) * scale) / height)
          .withSize(Math.max(box.width(), box.height()) * scale / shortEdge));
    }

    if (extras.isEmpty()) return List.copyOf(result);
    double step = Math.min(.19 * width, (width - 2 * padding) / extras.size());
    double first = (width - step * (extras.size() - 1)) / 2;
    for (int i = 0; i < extras.size(); i++) {
      var control = extras.get(i);
      result.add(control.move((first + i * step) / width, (height - padding - rowHeight / 2) / height)
          .withSize(Math.min(control.size(), Math.min(.085, step * .8 / shortEdge))));
    }
    return List.copyOf(result);
  }
}
