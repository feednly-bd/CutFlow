import 'package:flutter/material.dart';
import '../../shared/icons/icon_tokens.dart';
import 'colors.dart';
import 'slider_style.dart';

/// Light and dark themes built from the central [AppPalette] tokens:
/// every screen, toolbar, card, popup, input and control reads the same
/// token for the same job, in both modes.
class AppTheme {
  AppTheme._();

  static ThemeData light() => _build(AppPalette.light, Brightness.light);
  static ThemeData dark() => _build(AppPalette.dark, Brightness.dark);

  /// Every button has the same LIGHT rounded corner (Material 3 would make them pill shaped).
  static const double buttonRadius = 8;
  static final OutlinedBorder _buttonShape = RoundedRectangleBorder(
    borderRadius: BorderRadius.circular(buttonRadius),
  );

  static ThemeData _build(AppPalette p, Brightness brightness) {
    final cs = ColorScheme(
      brightness: brightness,
      primary: p.primaryButton,
      onPrimary: p.buttonText,
      primaryContainer: p.selectedBackground,
      onPrimaryContainer: p.primaryText,
      secondary: p.activeIcon,
      onSecondary: p.buttonText,
      secondaryContainer: p.selectedBackground,
      onSecondaryContainer: p.primaryText,
      tertiary: p.activeIcon,
      onTertiary: p.buttonText,
      tertiaryContainer: p.selectedBackground,
      onTertiaryContainer: p.primaryText,
      error: brightness == Brightness.dark
          ? const Color(0xFFFF6B6B)
          : const Color(0xFFDC2626),
      onError: p.buttonText,
      errorContainer: brightness == Brightness.dark
          ? const Color(0xFF3A1E22)
          : const Color(0xFFFEE2E2),
      onErrorContainer: brightness == Brightness.dark
          ? const Color(0xFFFFB4B4)
          : const Color(0xFF991B1B),
      surface: p.mainBackground,
      onSurface: p.primaryText,
      surfaceDim: p.mainBackground,
      surfaceBright: p.cardBackground,
      surfaceContainerLowest: p.mainBackground,
      surfaceContainerLow: p.secondaryBackground,
      surfaceContainer: p.secondaryBackground,
      surfaceContainerHigh: p.cardBackground,
      surfaceContainerHighest: p.cardBackground,
      onSurfaceVariant: p.secondaryText,
      outline: p.border,
      outlineVariant: p.border,
      shadow: AppColors.black,
      scrim: AppColors.black,
      inverseSurface: p.primaryText,
      onInverseSurface: p.mainBackground,
      inversePrimary: p.primaryButton,
      surfaceTint: Colors.transparent,
    );

    final textTheme = Typography.material2021(
      platform: TargetPlatform.android,
    ).black.apply(bodyColor: p.primaryText, displayColor: p.primaryText);

    return ThemeData(
      useMaterial3: true,
      brightness: brightness,
      colorScheme: cs,
      extensions: [p],
      scaffoldBackgroundColor: p.mainBackground,
      canvasColor: p.mainBackground,
      cardColor: p.cardBackground,
      dividerColor: p.border,
      textTheme: textTheme,
      appBarTheme: AppBarTheme(
        scrolledUnderElevation: 0,
        surfaceTintColor: Colors.transparent,
        backgroundColor: p.toolbarBackground,
        foregroundColor: p.primaryText,
        iconTheme: IconThemeData(color: p.inactiveIcon, size: kIconDefaultSize),
        titleTextStyle: TextStyle(
          color: p.primaryText,
          fontSize: 17,
          fontWeight: FontWeight.w600,
        ),
      ),
      navigationBarTheme: NavigationBarThemeData(
        backgroundColor: p.toolbarBackground,
        indicatorColor: p.selectedBackground,
        iconTheme: WidgetStateProperty.resolveWith(
          (s) => IconThemeData(
            color: s.contains(WidgetState.selected)
                ? p.activeIcon
                : p.inactiveIcon,
          ),
        ),
        labelTextStyle: WidgetStateProperty.resolveWith(
          (s) => TextStyle(
            fontSize: 12,
            color: s.contains(WidgetState.selected)
                ? p.activeIcon
                : p.secondaryText,
          ),
        ),
      ),
      bottomNavigationBarTheme: BottomNavigationBarThemeData(
        backgroundColor: p.toolbarBackground,
        selectedItemColor: p.activeIcon,
        unselectedItemColor: p.inactiveIcon,
      ),
      tabBarTheme: TabBarThemeData(
        labelColor: p.activeIcon,
        unselectedLabelColor: p.secondaryText,
        indicatorColor: p.activeIcon,
        dividerColor: p.border,
      ),
      cardTheme: CardThemeData(
        color: p.cardBackground,
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(12),
          side: BorderSide(color: p.border),
        ),
      ),
      dialogTheme: DialogThemeData(
        backgroundColor: p.popupBackground,
        surfaceTintColor: Colors.transparent,
        titleTextStyle: TextStyle(
          color: p.primaryText,
          fontSize: 17,
          fontWeight: FontWeight.w600,
        ),
        contentTextStyle: TextStyle(color: p.secondaryText, fontSize: 14),
      ),
      bottomSheetTheme: BottomSheetThemeData(
        backgroundColor: p.popupBackground,
        surfaceTintColor: Colors.transparent,
        modalBackgroundColor: p.popupBackground,
      ),
      popupMenuTheme: PopupMenuThemeData(
        color: p.popupBackground,
        surfaceTintColor: Colors.transparent,
        textStyle: TextStyle(color: p.primaryText, fontSize: 14),
      ),
      menuTheme: MenuThemeData(
        style: MenuStyle(
          backgroundColor: WidgetStatePropertyAll(p.popupBackground),
          surfaceTintColor: const WidgetStatePropertyAll(Colors.transparent),
        ),
      ),
      inputDecorationTheme: InputDecorationTheme(
        filled: true,
        fillColor: p.inputBackground,
        hintStyle: TextStyle(color: p.disabledText),
        labelStyle: TextStyle(color: p.secondaryText),
        border: OutlineInputBorder(
          borderRadius: BorderRadius.circular(8),
          borderSide: BorderSide(color: p.border),
        ),
        enabledBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(8),
          borderSide: BorderSide(color: p.border),
        ),
        focusedBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(8),
          borderSide: BorderSide(color: p.primaryButton, width: 1.5),
        ),
        disabledBorder: OutlineInputBorder(
          borderRadius: BorderRadius.circular(8),
          borderSide: BorderSide(color: p.border),
        ),
      ),
      dropdownMenuTheme: DropdownMenuThemeData(
        menuStyle: MenuStyle(
          backgroundColor: WidgetStatePropertyAll(p.popupBackground),
        ),
        inputDecorationTheme: InputDecorationTheme(
          filled: true,
          fillColor: p.inputBackground,
        ),
      ),
      chipTheme: ChipThemeData(
        backgroundColor: p.cardBackground,
        selectedColor: p.selectedBackground,
        disabledColor: p.inputBackground,
        labelStyle: TextStyle(color: p.primaryText),
        secondaryLabelStyle: TextStyle(color: p.primaryText),
        side: BorderSide(color: p.border),
        surfaceTintColor: Colors.transparent,
      ),
      segmentedButtonTheme: SegmentedButtonThemeData(
        style: SegmentedButton.styleFrom(
          shape: _buttonShape,
          backgroundColor: p.cardBackground,
          foregroundColor: p.secondaryText,
          selectedBackgroundColor: p.selectedBackground,
          selectedForegroundColor: p.activeIcon,
          side: BorderSide(color: p.border),
        ),
      ),
      switchTheme: SwitchThemeData(
        thumbColor: WidgetStateProperty.resolveWith(
          (s) =>
              s.contains(WidgetState.selected) ? p.buttonText : p.inactiveIcon,
        ),
        trackColor: WidgetStateProperty.resolveWith(
          (s) => s.contains(WidgetState.selected) ? p.primaryButton : p.border,
        ),
      ),
      checkboxTheme: CheckboxThemeData(
        fillColor: WidgetStateProperty.resolveWith(
          (s) => s.contains(WidgetState.selected)
              ? p.primaryButton
              : Colors.transparent,
        ),
        checkColor: WidgetStatePropertyAll(p.buttonText),
        side: BorderSide(color: p.inactiveIcon),
      ),
      radioTheme: RadioThemeData(
        fillColor: WidgetStateProperty.resolveWith(
          (s) => s.contains(WidgetState.selected)
              ? p.primaryButton
              : p.inactiveIcon,
        ),
      ),
      sliderTheme: appSliderTheme(cs),
      progressIndicatorTheme: ProgressIndicatorThemeData(
        color: p.primaryButton,
        linearTrackColor: p.border,
        circularTrackColor: p.border,
      ),
      snackBarTheme: SnackBarThemeData(
        backgroundColor: p.cardBackground,
        contentTextStyle: TextStyle(color: p.primaryText),
        actionTextColor: p.activeIcon,
      ),
      dividerTheme: DividerThemeData(color: p.border, thickness: 1),
      listTileTheme: ListTileThemeData(
        iconColor: p.inactiveIcon,
        textColor: p.primaryText,
        selectedColor: p.activeIcon,
        selectedTileColor: p.selectedBackground,
      ),
      drawerTheme: DrawerThemeData(
        backgroundColor: p.secondaryBackground,
        surfaceTintColor: Colors.transparent,
      ),
      tooltipTheme: TooltipThemeData(
        decoration: BoxDecoration(
          color: p.cardBackground,
          borderRadius: BorderRadius.circular(6),
          border: Border.all(color: p.border),
        ),
        textStyle: TextStyle(color: p.primaryText, fontSize: 12),
      ),
      iconTheme: IconThemeData(size: kIconDefaultSize, color: p.inactiveIcon),
      filledButtonTheme: FilledButtonThemeData(
        style: FilledButton.styleFrom(
          shape: _buttonShape,
          backgroundColor: p.primaryButton,
          foregroundColor: p.buttonText,
          disabledBackgroundColor: p.border,
          disabledForegroundColor: p.disabledText,
        ),
      ),
      elevatedButtonTheme: ElevatedButtonThemeData(
        style: ElevatedButton.styleFrom(
          shape: _buttonShape,
          backgroundColor: p.primaryButton,
          foregroundColor: p.buttonText,
          disabledBackgroundColor: p.border,
          disabledForegroundColor: p.disabledText,
        ),
      ),
      outlinedButtonTheme: OutlinedButtonThemeData(
        style: OutlinedButton.styleFrom(
          shape: _buttonShape,
          foregroundColor: p.primaryText,
          side: BorderSide(color: p.border),
          disabledForegroundColor: p.disabledText,
        ),
      ),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          shape: _buttonShape,
          foregroundColor: p.activeIcon,
          disabledForegroundColor: p.disabledText,
        ),
      ),
      floatingActionButtonTheme: FloatingActionButtonThemeData(
        shape: _buttonShape,
        backgroundColor: p.primaryButton,
        foregroundColor: p.buttonText,
      ),
      iconButtonTheme: IconButtonThemeData(
        style: IconButton.styleFrom(
          shape: _buttonShape,
          iconSize: kIconDefaultSize,
          foregroundColor: p.inactiveIcon,
          disabledForegroundColor: p.disabledText,
        ),
      ),
    );
  }
}
