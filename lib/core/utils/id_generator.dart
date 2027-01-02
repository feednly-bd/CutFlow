int _uidCounter = 0;

/// Generates a unique id for projects and layers.
String uid() => '${DateTime.now().microsecondsSinceEpoch}_${_uidCounter++}';
