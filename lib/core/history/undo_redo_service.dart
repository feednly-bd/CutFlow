import '../utils/constants.dart';
import 'editor_command.dart';

/// Snapshot-based undo / redo stacks.
class UndoRedoService {
  final List<ProjectSnapshot> _undo = [];
  final List<ProjectSnapshot> _redo = [];

  int _records = 0;

  /// How many steps were ever recorded (lets a Close / Done session know
  /// how many Undo steps it created).
  int get recordCount => _records;

  /// Drops the last [n] recorded steps (a cancelled session leaves no trace).
  void rollback(int n) {
    for (var i = 0; i < n && _undo.isNotEmpty; i++) {
      _undo.removeLast();
    }
  }

  bool get canUndo => _undo.isNotEmpty;
  bool get canRedo => _redo.isNotEmpty;

  /// Records the state BEFORE a change and clears the redo stack.
  void record(ProjectSnapshot before) {
    _records++;
    _undo.add(before);
    if (_undo.length > kMaxHistory) _undo.removeAt(0);
    _redo.clear();
  }

  /// Returns the state to restore, or null when nothing to undo.
  ProjectSnapshot? undo(ProjectSnapshot current) {
    if (_undo.isEmpty) return null;
    _redo.add(current);
    return _undo.removeLast();
  }

  /// Returns the state to restore, or null when nothing to redo.
  ProjectSnapshot? redo(ProjectSnapshot current) {
    if (_redo.isEmpty) return null;
    _undo.add(current);
    return _redo.removeLast();
  }
}
