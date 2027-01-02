import 'package:flutter/painting.dart';

/// Helpers for ARGB ints (HEX / RGB / HSV conversions).
int chA(int argb) => (argb >> 24) & 0xFF;
int chR(int argb) => (argb >> 16) & 0xFF;
int chG(int argb) => (argb >> 8) & 0xFF;
int chB(int argb) => argb & 0xFF;

int argbFrom(int a, int r, int g, int b) =>
    (((a.clamp(0, 255) << 24) | (r.clamp(0, 255) << 16) | (g.clamp(0, 255) << 8) | b.clamp(0, 255)) & 0xFFFFFFFF);

String hex6(int argb) => (argb & 0xFFFFFF).toRadixString(16).padLeft(6, '0').toUpperCase();

/// `RRGGBB`, `RGB`, optionally prefixed by `#`. Returns an opaque ARGB int or null.
int? parseHexColor(String? input) {
  var t = (input ?? '').trim().replaceAll('#', '');
  if (t.length == 3) t = t.split('').map((c) => '$c$c').join();
  if (t.length != 6) return null;
  final n = int.tryParse(t, radix: 16);
  if (n == null) return null;
  return 0xFF000000 | n;
}

HSVColor hsvOfArgb(int argb) => HSVColor.fromColor(Color(argb));

int argbOfHsv(HSVColor h) => h.toColor().toARGB32();

