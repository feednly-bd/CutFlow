import 'package:flutter/material.dart';
import '../../core/models/editor_element_model.dart' show ShapeKind;
import 'shape_model.dart';
import 'shape_thumb.dart';

/// "Shapes" button on the Elements tab: pick a shape, then [onPick] opens the
/// Custom Size & Position setup (the shape is only added after Apply).
void showShapePicker(BuildContext context, void Function(ShapeChoice) onPick, {ShapeKind? current}) {
  showModalBottomSheet(
    context: context,
    isScrollControlled: true,
    builder: (ctx) {
      final cs = Theme.of(ctx).colorScheme;
      return SafeArea(
        child: ConstrainedBox(
          constraints: BoxConstraints(maxHeight: MediaQuery.of(ctx).size.height * 0.6),
          child: GridView.builder(
            padding: const EdgeInsets.fromLTRB(12, 16, 12, 12),
            gridDelegate: const SliverGridDelegateWithMaxCrossAxisExtent(
              maxCrossAxisExtent: 92,
              mainAxisSpacing: 8,
              crossAxisSpacing: 8,
              childAspectRatio: 0.85,
            ),
            itemCount: kShapeChoices.length,
            itemBuilder: (_, i) {
              final s = kShapeChoices[i];
              return InkWell(
                borderRadius: BorderRadius.circular(12),
                onTap: () {
                  Navigator.pop(ctx);
                  onPick(s);
                },
                child: Container(
                  decoration: BoxDecoration(
                    color: s.kind == current ? cs.primaryContainer : cs.surfaceContainerHighest,
                    borderRadius: BorderRadius.circular(12),
                    border: s.kind == current ? Border.all(color: cs.primary, width: 1.6) : null,
                  ),
                  padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 8),
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      ShapeThumb(kind: s.kind, size: 44),
                      const SizedBox(height: 6),
                      Text(
                        s.label,
                        maxLines: 2,
                        textAlign: TextAlign.center,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(fontSize: 11),
                      ),
                    ],
                  ),
                ),
              );
            },
          ),
        ),
      );
    },
  );
}
