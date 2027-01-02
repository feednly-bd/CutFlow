import 'package:flutter/material.dart';
import '../features/editor/editor_controller.dart';
import '../features/editor/editor_screen.dart';

/// Navigation targets. The app uses plain `Navigator.push` routes.
///
/// The route's result is normally null (the editor was closed). When the user
/// starts a template from inside the editor (Filter > Template) it is the
/// controller of the NEW project, which the caller opens next.
MaterialPageRoute<EditorController> editorRoute(EditorController c) =>
    MaterialPageRoute<EditorController>(builder: (_) => EditorScreen(c: c));
