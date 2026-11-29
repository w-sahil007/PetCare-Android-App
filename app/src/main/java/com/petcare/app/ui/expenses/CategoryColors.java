package com.petcare.app.ui.expenses;

import android.content.Context;

import androidx.core.content.ContextCompat;

import com.petcare.app.R;

/**
 * Assigns a consistent color to each expense category name, shared by the
 * donut chart, the category breakdown pills, and each row's icon badge so
 * the same category always reads the same color everywhere on screen.
 * Categories are free text (whatever the user types), not a fixed enum, so
 * this cycles through a small palette by category name rather than a
 * hardcoded Food/Vet/Supplies/Grooming switch.
 */
public final class CategoryColors {

    private CategoryColors() {}

    private static final int[] PALETTE_RES = {
            R.color.expense_chip_food,
            R.color.expense_chip_vet,
            R.color.expense_chip_supplies,
            R.color.expense_chip_grooming,
            R.color.pale_blue,
            R.color.steel_blue,
    };

    public static int colorFor(Context context, String category) {
        String key = category == null ? "" : category.trim().toLowerCase();
        int index = Math.floorMod(key.hashCode(), PALETTE_RES.length);
        return ContextCompat.getColor(context, PALETTE_RES[index]);
    }
}
