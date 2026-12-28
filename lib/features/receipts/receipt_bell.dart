import 'package:flutter/material.dart';
import 'package:odon_booking/shared/widgets/odon_ui.dart';

import 'receipt_center.dart';
import 'receipts_screen.dart';

/// Bell for the home bar, with the number of payments not cleared yet.
class ReceiptBell extends StatelessWidget {
  const ReceiptBell({super.key});

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: ReceiptCenter.instance,
      builder: (context, _) {
        final count = ReceiptCenter.instance.pending.length;
        return IconButton(
          tooltip: count == 0 ? 'Payments to check' : 'Payments to check: $count waiting',
          icon: Badge.count(
            count: count,
            isLabelVisible: count > 0,
            backgroundColor: AppColors.danger,
            child: Icon(
                count > 0 ? Icons.notifications_active_outlined : Icons.notifications_none_rounded,
                size: 22),
          ),
          onPressed: () => Navigator.push(
              context, MaterialPageRoute(builder: (_) => const ReceiptsScreen())),
        );
      },
    );
  }
}
