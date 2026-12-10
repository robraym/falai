package br.com.falai;

import android.app.Application;
import android.content.Context;
import android.view.ContextThemeWrapper;
import android.widget.LinearLayout;
import java.util.*;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 28)
public class RowsAdapterSelectionTest {
    private RowsAdapter adapter;
    private Context context;
    private final Set<String> selected = new LinkedHashSet<>();
    private final List<String> opened = new ArrayList<>();
    private final List<RowsAdapter.Row> rows = new ArrayList<>();
    @Before public void setup() {
        context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Falai);
        adapter = new RowsAdapter();
        for (String id : List.of("one", "two")) rows.add(new RowsAdapter.Row(id, id, "", "", "", () -> opened.add(id), () -> {
            if (!selected.remove(id)) selected.add(id); adapter.setSelected(selected);
        }, 0, true));
        adapter.submit(rows);
    }
    private RowsAdapter.Holder holder(int position) {
        RowsAdapter.Holder holder = adapter.onCreateViewHolder(new LinearLayout(context), 0);
        LinearLayout content = new LinearLayout(context);
        ((LinearLayout) holder.itemView).addView(content);
        adapter.bindActions(content, rows.get(position));
        adapter.onBindViewHolder(holder, position, List.of("selection")); return holder;
    }
    private LinearLayout content(RowsAdapter.Holder holder) { return (LinearLayout) ((LinearLayout) holder.itemView).getChildAt(0); }
    @Test public void holdThenTapsSelectSeveralRowsWithoutOpeningAConversation() {
        RowsAdapter.Holder first = holder(0), second = holder(1);
        content(first).performLongClick(); content(second).performClick();
        assertEquals(Set.of("one", "two"), selected); assertTrue(opened.isEmpty());
        content(first).performClick(); assertEquals(Set.of("two"), selected);
        content(second).performClick(); assertTrue(selected.isEmpty());
        content(first).performClick(); assertEquals(List.of("one"), opened);
    }
    @Test public void highlightIsRemovedWhenSelectionIsCanceledOrRowIsRecycled() {
        RowsAdapter.Holder holder = holder(0);
        adapter.setSelected(Set.of("one")); adapter.onBindViewHolder(holder, 0, List.of("selection"));
        assertTrue(holder.itemView.isSelected()); assertNotNull(holder.itemView.getForeground());
        adapter.onBindViewHolder(holder, 1, List.of("selection"));
        assertFalse(holder.itemView.isSelected()); assertNull(holder.itemView.getForeground());
        adapter.setSelected(Collections.emptySet()); adapter.onBindViewHolder(holder, 0, List.of("selection"));
        assertFalse(holder.itemView.isSelected()); assertNull(holder.itemView.getForeground());
    }
}
