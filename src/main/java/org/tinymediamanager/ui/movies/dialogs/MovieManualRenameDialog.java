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
package org.tinymediamanager.ui.movies.dialogs;

import ca.odell.glazedlists.BasicEventList;
import ca.odell.glazedlists.EventList;
import ca.odell.glazedlists.swing.GlazedListsSwing;
import net.miginfocom.swing.MigLayout;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tinymediamanager.core.MediaFileType;
import org.tinymediamanager.core.RenamerPreviewContainer;
import org.tinymediamanager.core.RenamerPreviewContainer.MediaFileTypeContainer;
import org.tinymediamanager.core.TmmResourceBundle;
import org.tinymediamanager.core.Utils;
import org.tinymediamanager.core.movie.MovieComparator;
import org.tinymediamanager.core.movie.MovieModuleManager;
import org.tinymediamanager.core.movie.MovieSettings;
import org.tinymediamanager.core.movie.entities.Movie;
import org.tinymediamanager.core.movie.renamer.MovieRenameTarget;
import org.tinymediamanager.core.movie.renamer.MovieRenamer;
import org.tinymediamanager.core.movie.renamer.MovieRenamerPreview;
import org.tinymediamanager.core.movie.renamer.MovieRenamerProfile;
import org.tinymediamanager.core.movie.tasks.MovieRenameTask;
import org.tinymediamanager.core.threading.TmmTaskManager;
import org.tinymediamanager.ui.TmmFontHelper;
import org.tinymediamanager.ui.components.label.TmmLabel;
import org.tinymediamanager.ui.components.table.RenamerTableFormat;
import org.tinymediamanager.ui.components.table.TmmTable;
import org.tinymediamanager.ui.components.table.TmmTableModel;
import org.tinymediamanager.ui.dialogs.TmmDialog;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The class {@link MovieManualRenameDialog} lets the user edit the folder name and video basename of movies before renaming them.
 *
 * @author Manuel Laggner
 */
public class MovieManualRenameDialog extends TmmDialog {
    private static final Logger LOGGER = LoggerFactory.getLogger(MovieManualRenameDialog.class);

    private final MovieSettings settings;
    private final List<Movie> movies;
    private final JComboBox<String> cbRenamerProfile;
    private final JTextField tfFolder;
    private final JTextField tfBasename;
    private final JLabel lblTitle;
    private final JLabel lblOldFolder;
    private final EventList<MediaFileTypeContainer> previewFiles;
    private final TmmTable previewTable;
    private final Timer previewTimer;
    private final JTextArea taStatus;

    private int currentIndex = 0;
    private String selectedProfileName = MovieRenamerProfile.DEFAULT_RENAMER_PROFILE;
    private boolean updatingProfile = false;
    private final AtomicInteger previewGeneration = new AtomicInteger();

    /**
     * Create a new manual rename dialog.
     *
     * @param selectedMovies the movies to process
     */
    public MovieManualRenameDialog(List<Movie> selectedMovies) {
        super(TmmResourceBundle.getString("movie.rename.manual.title"), "movieManualRename");

        if (selectedMovies == null || selectedMovies.isEmpty()) {
            throw new IllegalArgumentException("At least one movie is needed");
        }

        settings = MovieModuleManager.getInstance().getSettings();
        movies = new ArrayList<>(selectedMovies);
        movies.sort(new MovieComparator());

        JPanel content = new JPanel(new MigLayout("insets 10, gap rel, hidemode 3", "[][grow]", "[][shrink 0][][][][][shrink 0][][][]"));
        getContentPane().add(content, BorderLayout.CENTER);

        lblTitle = new JLabel("");
        TmmFontHelper.changeFont(lblTitle, 1.33, Font.BOLD);
        content.add(lblTitle, "cell 0 0 2 1,growx");

        content.add(new JSeparator(), "cell 0 1 2 1,growx");

        content.add(new TmmLabel(TmmResourceBundle.getString("Settings.renamer.profile")), "cell 0 2");
        cbRenamerProfile = new JComboBox<>();
        content.add(cbRenamerProfile, "cell 1 2,growx");

        content.add(new TmmLabel(TmmResourceBundle.getString("renamer.oldfolder")), "cell 0 3");
        lblOldFolder = new JLabel("");
        content.add(lblOldFolder, "cell 1 3,growx");

        content.add(new TmmLabel(TmmResourceBundle.getString("renamer.newfolder")), "cell 0 4");
        tfFolder = new JTextField();
        tfFolder.setToolTipText(TmmResourceBundle.getString("movie.rename.manual.newfolder.hint"));
        content.add(tfFolder, "cell 1 4,growx");

        content.add(new TmmLabel(TmmResourceBundle.getString("movie.rename.manual.newfilename")), "cell 0 5");
        tfBasename = new JTextField();
        tfBasename.setToolTipText(TmmResourceBundle.getString("movie.rename.manual.newfilename.hint"));
        content.add(tfBasename, "cell 1 5,growx");

        content.add(new JSeparator(), "cell 0 6 2 1,growx");

        content.add(new TmmLabel(TmmResourceBundle.getString("movie.rename.manual.result")), "cell 0 7 2 1");

        previewFiles = new BasicEventList<>();
        previewTable = new TmmTable(
                new TmmTableModel<>(GlazedListsSwing.swingThreadProxyList(previewFiles), new RenamerTableFormat()));
        JScrollPane scrollPanePreview = new JScrollPane();
        previewTable.configureScrollPane(scrollPanePreview);
        content.add(scrollPanePreview, "cell 0 8 2 1,push,height 130:130:,grow");

        previewTable.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                previewTable.adjustRowHeights();
            }
        });

        taStatus = new JTextArea();
        taStatus.setEditable(false);
        taStatus.setFocusable(false);
        taStatus.setOpaque(false);
        taStatus.setLineWrap(true);
        taStatus.setWrapStyleWord(true);
        taStatus.setForeground(Color.RED);
        taStatus.setVisible(false);
        content.add(taStatus, "cell 0 9 2 1,growx");

        previewTimer = new Timer(300, e -> updatePreview());
        previewTimer.setRepeats(false);

        for (String profileName : settings.getRenamerProfiles().keySet()) {
            cbRenamerProfile.addItem(profileName);
        }
        cbRenamerProfile.addActionListener(e -> {
            if (updatingProfile) {
                return;
            }
            if (cbRenamerProfile.getSelectedItem() instanceof String profileName) {
                selectedProfileName = profileName;
                updateGeneratedValues();
            }
        });

        DocumentListener documentListener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                schedulePreviewUpdate();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                schedulePreviewUpdate();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                schedulePreviewUpdate();
            }
        };
        tfFolder.getDocument().addDocumentListener(documentListener);
        tfBasename.getDocument().addDocumentListener(documentListener);

        JButton btnRename = new JButton(TmmResourceBundle.getString("Button.rename"));
        btnRename.addActionListener(e -> renameCurrentMovie());
        addDefaultButton(btnRename);

        JButton btnSkip = new JButton(TmmResourceBundle.getString("Button.skip"));
        btnSkip.addActionListener(e -> advance());
        addButton(btnSkip);

        JButton btnCancel = new JButton(TmmResourceBundle.getString("Button.cancel"));
        btnCancel.addActionListener(e -> setVisible(false));
        addButton(btnCancel);

        showCurrentMovie();
    }

    private Movie currentMovie() {
        if (currentIndex < 0 || currentIndex >= movies.size()) {
            return null;
        }
        return movies.get(currentIndex);
    }

    private String getRelativeMoviePath(Movie movie) {
        if (StringUtils.isBlank(movie.getDataSource())) {
            return movie.getPathNIO().toString();
        }
        try {
            return Utils.relPath(Paths.get(movie.getDataSource()), movie.getPathNIO());
        } catch (Exception e) {
            return movie.getPathNIO().toString();
        }
    }

    private void showCurrentMovie() {
        Movie movie = currentMovie();
        if (movie == null) {
            setVisible(false);
            return;
        }

        lblTitle.setText(movie.getTitleSortable());

        setTitle(TmmResourceBundle.getString("movie.rename.manual.title") + (movies.size() > 1 ? " " + (currentIndex + 1) + "/" + movies.size() : ""));

        lblOldFolder.setText(getRelativeMoviePath(movie));
        lblOldFolder.setToolTipText(movie.getPathNIO().toString());

        previewGeneration.incrementAndGet();
        setPreviewFiles(List.of());

        selectProfile(selectedProfileName);
        tfBasename.setEnabled(!movie.isDisc());
        setStatus("");
    }

    private void selectProfile(String profileName) {
        if (profileName == null || !settings.getRenamerProfiles().containsKey(profileName)) {
            profileName = MovieRenamerProfile.DEFAULT_RENAMER_PROFILE;
        }

        updatingProfile = true;
        cbRenamerProfile.setSelectedItem(profileName);
        updatingProfile = false;
        selectedProfileName = profileName;
        updateGeneratedValues();
    }

    private void updateGeneratedValues() {
        Movie movie = currentMovie();
        if (movie == null) {
            return;
        }

        MovieRenamerProfile renamerProfile = settings.getRenamerProfile(selectedProfileName);
        String folder = "";
        if (renamerProfile.isRenamerPathnameEnabled()) {
            folder = MovieRenamer.createDestinationForFoldername(renamerProfile, movie);
        }
        if (StringUtils.isBlank(folder)) {
            folder = getRelativeMoviePath(movie);
        }
        tfFolder.setText(folder);

        String basename = "";
        if (!movie.getMediaFiles(MediaFileType.VIDEO).isEmpty()) {
            basename = MovieRenamer.generateNewVideoBasename(movie, renamerProfile);
        }
        tfBasename.setText(basename);

        schedulePreviewUpdate();
    }

    private void schedulePreviewUpdate() {
        previewGeneration.incrementAndGet();
        previewTimer.restart();
    }

    private void setPreviewFiles(List<MediaFileTypeContainer> files) {
        previewFiles.clear();
        if (files != null) {
            previewFiles.addAll(files);
        }
        previewTable.adjustColumnPreferredWidths(5);
    }

    private void updatePreview() {
        Movie movie = currentMovie();
        if (movie == null) {
            return;
        }

        if (movie.getMediaFiles(MediaFileType.VIDEO).isEmpty()) {
            setPreviewFiles(List.of());
            return;
        }

        String folder = tfFolder.getText().strip();
        String basename = tfBasename.getText().strip();
        if (!movie.isDisc() && StringUtils.isBlank(basename)) {
            setPreviewFiles(List.of());
            return;
        }

        MovieRenamerProfile renamerProfile = new MovieRenamerProfile(settings.getRenamerProfile(selectedProfileName));
        MovieRenameTarget target = new MovieRenameTarget(folder, basename);
        int generation = previewGeneration.incrementAndGet();

        new SwingWorker<RenamerPreviewContainer, Void>() {
            @Override
            protected RenamerPreviewContainer doInBackground() {
                return new MovieRenamerPreview(movie, renamerProfile, target).generatePreview();
            }

            @Override
            protected void done() {
                if (generation != previewGeneration.get()) {
                    return;
                }
                try {
                    setPreviewFiles(get().getFiles());
                } catch (Exception e) {
                    LOGGER.warn("Could not create the rename preview for '{}' - '{}'", movie.getTitle(), e.getMessage());
                    setPreviewFiles(List.of());
                }
            }
        }.execute();
    }

    private void renameCurrentMovie() {
        Movie movie = currentMovie();
        if (movie == null) {
            return;
        }

        if (movie.getMediaFiles(MediaFileType.VIDEO).isEmpty()) {
            return;
        }

        String folder = tfFolder.getText().strip();
        String basename = tfBasename.getText().strip();
        if (!movie.isDisc() && StringUtils.isBlank(basename)) {
            showProblems(List.of(TmmResourceBundle.getString("movie.rename.manual.error.nofilename")));
            return;
        }

        MovieRenamerProfile renamerProfile = new MovieRenamerProfile(settings.getRenamerProfile(selectedProfileName));
        MovieRenameTarget target = new MovieRenameTarget(folder, basename);
        queueRenameTask(movie, renamerProfile, target);
        advance();
    }

    private void queueRenameTask(Movie movie, MovieRenamerProfile renamerProfile, MovieRenameTarget target) {
        TmmTaskManager.getInstance().addMainTask(new MovieRenameTask(movie, renamerProfile, target));
    }

    private void advance() {
        currentIndex++;
        if (currentIndex >= movies.size()) {
            setVisible(false);
        } else {
            showCurrentMovie();
        }
    }

    private void setStatus(String message) {
        taStatus.setForeground(UIManager.getColor("Label.foreground"));
        taStatus.setText(StringUtils.defaultString(message));
        taStatus.setVisible(StringUtils.isNotBlank(message));
    }

    private void showProblems(List<String> problems) {
        taStatus.setForeground(Color.RED);
        taStatus.setText(String.join("\n", problems));
        taStatus.setVisible(!problems.isEmpty());
        if (isVisible()) {
            pack();
        }
    }

    @Override
    public void setVisible(boolean visible) {
        if (!visible) {
            previewGeneration.incrementAndGet();
            previewTimer.stop();
        }
        super.setVisible(visible);
    }
}
