import 'dart:convert';
import '../models/project_model.dart';

/// A full snapshot of a project, used as one Undo/Redo step.
///
/// Snapshots are JSON strings (the same format as `project.json`), which keeps
/// the existing undo behaviour: every step is a complete, serialisable state.
typedef ProjectSnapshot = String;

ProjectSnapshot takeSnapshot(Project p) => jsonEncode(p.toJson());

Project restoreSnapshot(ProjectSnapshot s) =>
    Project.fromJson(jsonDecode(s) as Map<String, dynamic>);
