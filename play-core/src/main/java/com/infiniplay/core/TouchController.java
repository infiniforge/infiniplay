package com.infiniplay.core;

import java.util.HashMap;
import java.util.Map;

/** Touch ownership, floating origins and gestures. Frame scheduling belongs to the core host. */
public final class TouchController {
  public enum Mode { NORMAL, FLUID }
  public enum Curve {
    LINEAR, SOFT, QUICK;

    double apply(double magnitude) {
      return switch (this) {
        case LINEAR -> magnitude;
        case SOFT -> magnitude * magnitude;
        case QUICK -> Math.sqrt(magnitude);
      };
    }
  }

  public record Settings(Mode mode, boolean analogSimulation, int deadZone, int sensitivity, Curve curve) {
    public Settings {
      deadZone = Math.max(0, Math.min(45, deadZone));
      sensitivity = Math.max(50, Math.min(400, sensitivity));
    }

    public static Settings defaults() {
      return new Settings(Mode.NORMAL, false, 12, 200, Curve.LINEAR);
    }
  }

  public record Point(float x, float y) {}
  public record ButtonState(boolean held, boolean latched, int rate) {}

  public interface Output {
    void button(int slot, int key, ButtonState state, boolean cancelTap);
    void direction(int pointer, PadLayout.Control control, Point displacement);
    void reset();
    default boolean rawDirections() { return false; }
  }

  private enum Swipe { UP, DOWN, LEFT, RIGHT }
  private static final int[] FIRE_RATES = {0, 4, 8, 12};
  private static final ButtonState RELEASED = new ButtonState(false, false, 0);

  private static final class Button {
    int fingers;
    boolean latched;
    int rate;
    int slot;
    int key;
    ButtonState snapshot() { return new ButtonState(fingers > 0, latched, FIRE_RATES[rate]); }
  }

  private static final class Pointer {
    final int slot;
    final PadLayout.Control control;
    final Point origin;
    final float halfWidth, halfHeight, swipeDistance;
    boolean swiped;

    Pointer(int slot, PadLayout.Control control, Point origin, float halfWidth, float halfHeight,
        float swipeDistance) {
      this.slot = slot;
      this.control = control;
      this.origin = origin;
      this.halfWidth = Math.max(1, halfWidth);
      this.halfHeight = Math.max(1, halfHeight);
      this.swipeDistance = Math.max(1, swipeDistance);
    }

    boolean directional() { return isDirectional(control); }
  }

  private final Output output;
  private final Map<Integer, Pointer> pointers = new HashMap<>();
  private final Map<String, Pointer> directions = new HashMap<>();
  private final Map<String, Button> buttons = new HashMap<>();
  private Settings settings = Settings.defaults();

  public TouchController(Output output) { this.output = output; }
  public Settings settings() { return settings; }

  public void configure(Settings settings) {
    if (this.settings.equals(settings)) return;
    clear();
    this.settings = settings;
  }

  public boolean manages(PadLayout.Control control) {
    return isDirectional(control) || settings.mode() == Mode.FLUID ||
        (settings.analogSimulation() && control.kind() == PadLayout.Kind.DPAD);
  }

  private static boolean isDirectional(PadLayout.Control control) {
    return control.kind() == PadLayout.Kind.DPAD || control.kind() == PadLayout.Kind.STICK;
  }

  public void begin(int id, int slot, PadLayout.Control control, Point touch, Point center,
      float halfWidth, float halfHeight, float swipeDistance) {
    if (!manages(control) || pointers.containsKey(id) || directions.containsKey(control.id())) return;
    Point origin = settings.mode() == Mode.FLUID || !isDirectional(control) ? touch : center;
    var pointer = new Pointer(slot, control, origin, halfWidth, halfHeight, swipeDistance);
    pointers.put(id, pointer);
    if (pointer.directional()) {
      directions.put(control.id(), pointer);
      move(id, touch);
    } else {
      Button button = buttons.computeIfAbsent(control.id(), ignored -> new Button());
      button.slot = slot;
      button.key = control.key();
      button.fingers++;
      output.button(slot, control.key(), button.snapshot(), false);
    }
  }

  public void move(int id, Point touch) {
    Pointer pointer = pointers.get(id);
    if (pointer == null) return;
    float dx = touch.x() - pointer.origin.x();
    float dy = touch.y() - pointer.origin.y();
    if (pointer.directional()) {
      output.direction(id, pointer.control, pointer.control.kind() == PadLayout.Kind.DPAD && output.rawDirections()
          ? new Point(dx / pointer.halfWidth, dy / pointer.halfHeight)
          : new Point(axis(dx / pointer.halfWidth), axis(dy / pointer.halfHeight)));
    } else if (!pointer.swiped) {
      Swipe swipe = swipe(dx, dy, pointer.swipeDistance);
      if (swipe != null) {
        pointer.swiped = true;
        Button button = buttons.get(pointer.control.id());
        button.fingers--;
        switch (swipe) {
          case DOWN -> button.latched = true;
          case UP -> button.latched = false;
          case RIGHT -> button.rate = Math.min(button.rate + 1, FIRE_RATES.length - 1);
          case LEFT -> button.rate = Math.max(button.rate - 1, 0);
        }
        output.button(pointer.slot, pointer.control.key(), button.snapshot(), true);
      }
    }
  }

  public void end(int id, Point touch) {
    Pointer pointer = pointers.get(id);
    if (pointer == null) return;
    if (!pointer.directional()) move(id, touch);
    pointers.remove(id);
    if (pointer.directional()) {
      directions.remove(pointer.control.id());
      output.direction(id, pointer.control, new Point(0, 0));
    } else if (!pointer.swiped) {
      Button button = buttons.get(pointer.control.id());
      button.fingers--;
      output.button(pointer.slot, pointer.control.key(), button.snapshot(), false);
    }
  }

  public Point floatingOrigin(String control) {
    Pointer pointer = directions.get(control);
    return settings.mode() == Mode.FLUID && pointer != null ? pointer.origin : null;
  }

  public boolean hasAnalogPointer() {
    return directions.values().stream().anyMatch(p -> p.control.kind() == PadLayout.Kind.STICK);
  }

  public ButtonState button(String control) {
    Button button = buttons.get(control);
    return button == null ? RELEASED : button.snapshot();
  }

  public boolean hasPersistentButtons() {
    return buttons.values().stream().anyMatch(button -> button.latched || button.rate > 0);
  }

  public Map<String, ButtonState> persistentButtonStates() {
    Map<String, ButtonState> states = new HashMap<>();
    buttons.forEach((id, button) -> {
      if (button.latched || button.rate > 0)
        states.put(id, new ButtonState(false, button.latched, FIRE_RATES[button.rate]));
    });
    return Map.copyOf(states);
  }

  public void restoreButtonStates(Map<String, ButtonState> states, Iterable<PadLayout.Control> controls) {
    buttons.clear();
    int slot = 0;
    for (PadLayout.Control control : controls) {
      ButtonState state = states.get(control.id());
      if (state != null) {
        Button button = new Button();
        button.latched = state.latched();
        button.rate = rateIndex(state.rate());
        button.slot = slot;
        button.key = control.key();
        buttons.put(control.id(), button);
      }
      slot++;
    }
  }

  public void clear() {
    for (var tracked : pointers.entrySet()) {
      Pointer pointer = tracked.getValue();
      if (pointer.directional()) output.direction(tracked.getKey(), pointer.control, new Point(0, 0));
    }
    pointers.clear();
    directions.clear();
    buttons.values().forEach(button -> button.fingers = 0);
    output.reset();
    buttons.values().forEach(button -> output.button(button.slot, button.key, button.snapshot(), true));
  }

  private static int rateIndex(int rate) {
    for (int i = 0; i < FIRE_RATES.length; i++) if (FIRE_RATES[i] == rate) return i;
    return 0;
  }

  private float axis(float displacement) {
    double dead = settings.deadZone() / 100.0;
    double magnitude = Math.abs(displacement) * settings.sensitivity() / 100.0;
    double proportion = Math.max(0, Math.min(1, (magnitude - dead) / (1 - dead)));
    return (float) Math.copySign(settings.curve().apply(proportion), displacement);
  }

  private static Swipe swipe(float dx, float dy, float threshold) {
    float x = Math.abs(dx);
    float y = Math.abs(dy);
    if (x >= threshold && x >= y * 1.35f) return dx > 0 ? Swipe.RIGHT : Swipe.LEFT;
    if (y >= threshold && y >= x * 1.35f) return dy > 0 ? Swipe.DOWN : Swipe.UP;
    return null;
  }
}
