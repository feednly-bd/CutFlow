import 'package:flutter/painting.dart';

/// Helpers for the ARGB `int` colours stored in project JSON.
extension ArgbInt on int {
  /// Converts a stored ARGB int to a Flutter [Color].
  Color toColor() => Color(this);
}
