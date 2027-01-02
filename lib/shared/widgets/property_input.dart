import 'package:flutter/material.dart';

/// Simple text-entry dialog. Returns null when cancelled.
Future<String?> askText(BuildContext context, String title, String initial,
    {bool multiline = false, String? hint, bool number = false}) {
  final tc = TextEditingController(text: initial);
  return showDialog<String>(
    context: context,
    builder: (ctx) => AlertDialog(
      title: Text(title),
      content: TextField(
        controller: tc,
        autofocus: true,
        keyboardType: number ? const TextInputType.numberWithOptions(decimal: true) : null,
        minLines: 1,
        maxLines: multiline ? 6 : 1,
        decoration: InputDecoration(hintText: hint),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancel')),
        FilledButton(onPressed: () => Navigator.pop(ctx, tc.text), child: const Text('OK')),
      ],
    ),
  );
}
