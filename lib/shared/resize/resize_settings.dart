import 'package:flutter/foundation.dart';

/// "Maintain Ratio: Enabled / Disabled" — shown ONLY inside the Relative
/// Size (Resize) panel, and OFF by default.
///
/// It affects ONLY the Width / Height sliders there. It is deliberately not
/// in the top navigation bar, and canvas handle drags never read it: middle
/// handles always change Width or Height alone, and the bottom-right handle
/// always changes the overall size (ratio kept). Switching it never changes
/// any object's size.
class ResizeSettings extends ChangeNotifier {
  ResizeSettings._();
  static final ResizeSettings instance = ResizeSettings._();

  bool _maintainRatio = false; // default OFF
  bool get maintainRatio => _maintainRatio;
  set maintainRatio(bool v) {
    if (_maintainRatio == v) return;
    _maintainRatio = v;
    notifyListeners();
  }
}
