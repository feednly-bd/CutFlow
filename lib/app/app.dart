import 'package:flutter/material.dart';
import '../core/services/app_settings.dart';
import '../features/home/home_screen.dart';
import 'theme/app_theme.dart';

class PixelorApp extends StatelessWidget {
  const PixelorApp({super.key});

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: AppSettings.instance,
      builder: (context, _) => MaterialApp(
        title: 'PixeLor',
        debugShowCheckedModeBanner: false,
        themeMode: AppSettings.instance.themeMode,
        theme: AppTheme.light(),
        darkTheme: AppTheme.dark(),
        home: const HomeScreen(),
      ),
    );
  }
}
