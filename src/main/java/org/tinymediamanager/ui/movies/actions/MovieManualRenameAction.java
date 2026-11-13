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
package org.tinymediamanager.ui.movies.actions;

import org.tinymediamanager.core.TmmResourceBundle;
import org.tinymediamanager.core.movie.entities.Movie;
import org.tinymediamanager.ui.actions.TmmAction;
import org.tinymediamanager.ui.components.toast.TmmToastManager;
import org.tinymediamanager.ui.movies.MovieUIModule;
import org.tinymediamanager.ui.movies.dialogs.MovieManualRenameDialog;

import java.awt.event.ActionEvent;
import java.util.List;

/**
 * The class {@link MovieManualRenameAction} is used to manually rename movies.
 *
 * @author Manuel Laggner
 */
public class MovieManualRenameAction extends TmmAction {

    public MovieManualRenameAction() {
        putValue(NAME, TmmResourceBundle.getString("movie.rename.manual"));
        putValue(SHORT_DESCRIPTION, TmmResourceBundle.getString("movie.rename.manual.hint"));
    }

    @Override
    protected void processAction(ActionEvent e) {
        List<Movie> selectedMovies = MovieUIModule.getInstance().getSelectionModel().getSelectedMovies();

        if (selectedMovies.isEmpty()) {
            TmmToastManager.showErrorToast(MovieUIModule.getInstance().getDetailPanel(), TmmResourceBundle.getString("movie.rename.manual"),
                    TmmResourceBundle.getString("tmm.nothingselected"));
            return;
        }

        MovieManualRenameDialog dialog = new MovieManualRenameDialog(selectedMovies);
        dialog.setVisible(true);
    }
}
