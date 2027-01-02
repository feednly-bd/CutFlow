import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'canvas_presets.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Result of the Image Size dialog (OK).
class CanvasSizeResult {
  const CanvasSizeResult(this.w, this.h);
  final int w;
  final int h;
}

/// Smallest / largest canvas side (px). The upper limit matches the export limit.
const int kMinCanvasSide = 100;
const int kMaxCanvasSide = 6000;

int _gcd(int a, int b) => b == 0 ? a : _gcd(b, a % b);

/// "1280 x 1280" -> "1:1". Odd sizes whose reduced ratio is still large are
/// shown as a decimal ("1.29:1").
String aspectRatioLabel(int w, int h) {
  if (w <= 0 || h <= 0) return '–';
  final g = _gcd(w, h);
  final a = w ~/ g, b = h ~/ g;
  if (a > 50 || b > 50) return '${(w / h).toStringAsFixed(2)}:1';
  return '$a:$b';
}

/// Image Size: aspect ratio, preset, width and height.
///
/// A photo background is never stretched or zoomed to the new size; if the
/// canvas stops matching the photo, Ambient Mode switches on (the note under
/// the fields says so).
class CanvasSizeDialog extends StatefulWidget {
  const CanvasSizeDialog({super.key, required this.width, required this.height, this.photoW = 0, this.photoH = 0});

  final int width;
  final int height;

  /// Own size of the photo background (0 = no photo background).
  final int photoW, photoH;

  @override
  State<CanvasSizeDialog> createState() => _CanvasSizeDialogState();
}

class _CanvasSizeDialogState extends State<CanvasSizeDialog> {
  static const String _custom = 'Custom';

  late final TextEditingController _w = TextEditingController(text: '${widget.width}');
  late final TextEditingController _h = TextEditingController(text: '${widget.height}');
  late String _preset = _presetFor(widget.width, widget.height);

  @override
  void dispose() {
    _w.dispose();
    _h.dispose();
    super.dispose();
  }

  int? get _wv => int.tryParse(_w.text);
  int? get _hv => int.tryParse(_h.text);

  bool _valid(int? v) => v != null && v >= kMinCanvasSide && v <= kMaxCanvasSide;
  bool get _ok => _valid(_wv) && _valid(_hv);

  /// The photo background would no longer fit the typed size.
  bool get _photoMismatch =>
      widget.photoW > 0 && _ok && (_wv != widget.photoW || _hv != widget.photoH);

  /// The preset whose exact size is [w] x [h], else Custom.
  String _presetFor(int w, int h) {
    for (final e in canvasPresets.entries) {
      if (e.value[0].round() == w && e.value[1].round() == h) return e.key;
    }
    return _custom;
  }

  void _pickPreset(String? key) {
    if (key == null) return;
    setState(() {
      _preset = key;
      final s = canvasPresets[key];
      if (s != null) {
        _w.text = '${s[0].round()}';
        _h.text = '${s[1].round()}';
      }
    });
  }

  void _typed() => setState(() {
        final w = _wv, h = _hv;
        _preset = (w != null && h != null) ? _presetFor(w, h) : _custom;
      });

  Widget _field(String label, TextEditingController c) {
    final v = int.tryParse(c.text);
    final bad = c.text.isNotEmpty && !_valid(v);
    return Expanded(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: TextStyle(fontSize: 16, color: AppPalette.of(context).secondaryText)),
          TextField(
            controller: c,
            textAlign: TextAlign.center,
            keyboardType: TextInputType.number,
            inputFormatters: [FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter(5)],
            style: TextStyle(fontSize: 20, color: AppPalette.of(context).primaryText),
            cursorColor: AppColors.action,
            decoration: InputDecoration(
              isDense: true,
              errorText: bad ? '$kMinCanvasSide–$kMaxCanvasSide' : null,
              enabledBorder: UnderlineInputBorder(borderSide: BorderSide(color: AppPalette.of(context).secondaryText)),
              focusedBorder: const UnderlineInputBorder(borderSide: BorderSide(color: AppColors.action, width: 2)),
            ),
            onChanged: (_) => _typed(),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final w = _wv ?? 0, h = _hv ?? 0;
    // The dialog follows the app theme.
    return AlertDialog(
        backgroundColor: AppPalette.of(context).popupBackground,
        surfaceTintColor: Colors.transparent,
        shape: const RoundedRectangleBorder(borderRadius: BorderRadius.all(Radius.circular(4))),
        insetPadding: const EdgeInsets.symmetric(horizontal: 24, vertical: 24),
        contentPadding: const EdgeInsets.fromLTRB(18, 18, 18, 0),
        actionsPadding: const EdgeInsets.fromLTRB(8, 4, 12, 8),
        content: SizedBox(
          width: 420,
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Container(
                  padding: const EdgeInsets.symmetric(vertical: 14),
                  color: AppPalette.of(context).inputBackground,
                  child: Text.rich(
                    TextSpan(
                      style: TextStyle(fontSize: 18, color: AppPalette.of(context).secondaryText),
                      children: [
                        const TextSpan(text: 'aspect ratio : '),
                        TextSpan(
                          text: aspectRatioLabel(w, h),
                          style: const TextStyle(fontSize: 28, color: AppColors.ratioPink),
                        ),
                      ],
                    ),
                    textAlign: TextAlign.center,
                  ),
                ),
                const SizedBox(height: 22),
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 8),
                  decoration: BoxDecoration(
                    color: AppPalette.of(context).inputBackground,
                    border: Border.all(color: AppPalette.of(context).disabledText),
                  ),
                  child: Row(
                    children: [
                      Text('Preset', style: TextStyle(fontSize: 18, color: AppPalette.of(context).secondaryText)),
                      const SizedBox(width: 18),
                      Expanded(
                        child: DropdownButtonHideUnderline(
                          child: DropdownButton<String>(
                            value: _preset,
                            isExpanded: true,
                            dropdownColor: AppPalette.of(context).popupBackground,
                            iconEnabledColor: AppPalette.of(context).secondaryText,
                            icon: const AppIcon(AppIcons.chevronDown),
                            style: TextStyle(fontSize: 22, color: AppPalette.of(context).primaryText),
                            items: [
                              const DropdownMenuItem(value: _custom, child: Text(_custom)),
                              for (final k in canvasPresets.keys) DropdownMenuItem(value: k, child: Text(k)),
                            ],
                            onChanged: _pickPreset,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 8),
                Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    _field('Width', _w),
                    const SizedBox(width: 14),
                    _field('Height', _h),
                  ],
                ),
                if (_photoMismatch)
                  Padding(
                    padding: EdgeInsets.only(top: 12),
                    child: Text(
                      'Does not match the image size: the image stays as it is (no zoom / stretch) and Ambient Mode turns on automatically.',
                      style: TextStyle(fontSize: 13, color: AppPalette.of(context).secondaryText),
                    ),
                  ),
                const SizedBox(height: 10),
              ],
            ),
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('CANCEL', style: TextStyle(color: AppColors.action, fontSize: 16, fontWeight: FontWeight.w600)),
          ),
          TextButton(
            onPressed: _ok ? () => Navigator.pop(context, CanvasSizeResult(_wv!, _hv!)) : null,
            child: Text('OK',
                style: TextStyle(
                    color: _ok ? AppColors.action : AppPalette.of(context).disabledText, fontSize: 16, fontWeight: FontWeight.w600)),
          ),
        ],
    );
  }
}
