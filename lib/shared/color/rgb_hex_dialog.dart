import 'package:flutter/material.dart';
import 'color_math.dart';
import '../../app/theme/colors.dart';

/// Manual entry: HEX, red, green, blue and alpha (%), all kept in sync.
Future<int?> showRgbHexDialog(BuildContext context, int argb) {
  return showDialog<int>(context: context, builder: (_) => _RgbHexDialog(argb: argb));
}

class _RgbHexDialog extends StatefulWidget {
  const _RgbHexDialog({required this.argb});
  final int argb;

  @override
  State<_RgbHexDialog> createState() => _RgbHexDialogState();
}

class _RgbHexDialogState extends State<_RgbHexDialog> {
  late int _a = chA(widget.argb);
  late final TextEditingController _hex = TextEditingController(text: hex6(widget.argb));
  late final TextEditingController _r = TextEditingController(text: '${chR(widget.argb)}');
  late final TextEditingController _g = TextEditingController(text: '${chG(widget.argb)}');
  late final TextEditingController _b = TextEditingController(text: '${chB(widget.argb)}');
  late final TextEditingController _al = TextEditingController(text: '${(chA(widget.argb) * 100 / 255).round()}');
  int _rgb = 0;
  bool _syncing = false;

  @override
  void initState() {
    super.initState();
    _rgb = widget.argb & 0xFFFFFF;
  }

  @override
  void dispose() {
    for (final c in [_hex, _r, _g, _b, _al]) {
      c.dispose();
    }
    super.dispose();
  }

  int get _current => (_a << 24 | _rgb) & 0xFFFFFFFF;

  void _fromHex(String t) {
    if (_syncing) return;
    final v = parseHexColor(t);
    if (v == null) return;
    _syncing = true;
    setState(() {
      _rgb = v & 0xFFFFFF;
      _r.text = '${chR(v)}';
      _g.text = '${chG(v)}';
      _b.text = '${chB(v)}';
    });
    _syncing = false;
  }

  void _fromRgb() {
    if (_syncing) return;
    int? p(TextEditingController c, int fallback) {
      final n = int.tryParse(c.text.trim());
      if (n == null) return fallback;
      return n.clamp(0, 255);
    }

    final r = p(_r, chR(_rgb))!, g = p(_g, chG(_rgb))!, b = p(_b, chB(_rgb))!;
    _syncing = true;
    setState(() {
      _rgb = (r << 16) | (g << 8) | b;
      _hex.text = hex6(_rgb);
    });
    _syncing = false;
  }

  void _fromAlpha(String t) {
    final n = int.tryParse(t.trim());
    if (n == null) return;
    setState(() => _a = (n.clamp(0, 100) * 255 / 100).round());
  }

  Widget _row(String label, Color color, TextEditingController c, ValueChanged<String> onChanged,
      {int? maxLen, bool hex = false, String? prefix}) {
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: Row(children: [
        SizedBox(width: 64, child: Text(label, style: TextStyle(color: color, fontSize: 16, fontWeight: FontWeight.w500))),
        if (prefix != null) Padding(padding: const EdgeInsets.only(right: 6), child: Text(prefix, style: const TextStyle(fontSize: 18))),
        Expanded(
          child: TextField(
            controller: c,
            textAlign: TextAlign.center,
            maxLength: maxLen,
            style: const TextStyle(fontSize: 20),
            keyboardType: hex ? TextInputType.text : TextInputType.number,
            textCapitalization: hex ? TextCapitalization.characters : TextCapitalization.none,
            decoration: const InputDecoration(counterText: '', isDense: true),
            onChanged: onChanged,
          ),
        ),
      ]),
    );
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      insetPadding: const EdgeInsets.symmetric(horizontal: 24, vertical: 16),
      content: SingleChildScrollView(
        child: Column(mainAxisSize: MainAxisSize.min, children: [
          Container(
            width: 56,
            height: 56,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: Color(_current),
              border: Border.all(color: Colors.grey),
            ),
          ),
          _row('Hex', AppColors.hexAccent, _hex, _fromHex, maxLen: 6, hex: true, prefix: '#'),
          _row('Red', AppColors.channelRed, _r, (_) => _fromRgb(), maxLen: 3),
          _row('Green', AppColors.channelGreen, _g, (_) => _fromRgb(), maxLen: 3),
          _row('Blue', AppColors.channelBlue, _b, (_) => _fromRgb(), maxLen: 3),
          _row('Alpha %', Theme.of(context).colorScheme.onSurfaceVariant, _al, _fromAlpha, maxLen: 3),
        ]),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.pop(context), child: const Text('CANCEL')),
        TextButton(onPressed: () => Navigator.pop(context, _current), child: const Text('OK')),
      ],
    );
  }
}
