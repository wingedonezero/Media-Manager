/*
 * Copyright 2012 - 2026 Manuel Laggner
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.tinymediamanager.ui.components.table;

import org.tinymediamanager.core.RenamerPreviewContainer.MediaFileTypeContainer;
import org.tinymediamanager.core.TmmResourceBundle;
import org.tinymediamanager.ui.IconManager;
import org.tinymediamanager.ui.renderer.RenamerCellRenderer;

import javax.swing.ImageIcon;

/**
 * The class {@link RenamerTableFormat} renders the old and new filenames of a renamer preview.
 *
 * @author Manuel Laggner
 */
public class RenamerTableFormat extends TmmTableFormat<MediaFileTypeContainer> {

    public RenamerTableFormat() {
        /*
         * duped status
         */
        Column col = new Column("", "indicator", container -> container.duped ? IconManager.TABLE_ALERT : null, ImageIcon.class);
        col.setMinWidth(24);
        col.setMaxWidth(24);
        col.setColumnResizeable(false);
        col.setCellTooltip(container -> container.duped ? TmmResourceBundle.getString("renamer.duplicate") : null);
        addColumn(col);

        /*
         * old filename
         */
        col = new Column(TmmResourceBundle.getString("renamer.oldfiles"), "oldFilename", container -> container, MediaFileTypeContainer.class);
        col.setCellRenderer(RenamerCellRenderer.forOldFilenames());
        addColumn(col);

        /*
         * new filename
         */
        col = new Column(TmmResourceBundle.getString("renamer.newfiles"), "newFilename", container -> container, MediaFileTypeContainer.class);
        col.setCellRenderer(RenamerCellRenderer.forNewFilenames());
        addColumn(col);
    }
}
