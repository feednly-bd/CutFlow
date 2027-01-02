import 'package:flutter/material.dart';
import '../../app/theme/colors.dart';
import 'icon_tokens.dart';

/// Colour of an icon name (label): the same as the icon itself - #5F5F5F in light mode,
/// #FFFFFF in dark mode (`AppColors.iconFor`).
Color iconLabelColor(BuildContext context) => AppColors.iconFor(Theme.of(context).brightness);

/// Text style of every icon name (label) in the app: Light weight and the icon colour.
///
/// The font [fontSize] is passed in by each place and is NEVER derived from the icon size, so
/// making icons bigger never makes their names bigger.
TextStyle iconLabelStyle(BuildContext context, {required double fontSize, double? height, Color? color}) => TextStyle(
      fontSize: fontSize,
      height: height,
      fontWeight: kIconLabelWeight,
      color: color ?? iconLabelColor(context),
    );
