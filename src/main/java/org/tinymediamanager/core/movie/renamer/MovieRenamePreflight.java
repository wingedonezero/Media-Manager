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
package org.tinymediamanager.core.movie.renamer;

import org.apache.commons.lang3.StringUtils;
import org.tinymediamanager.core.MediaFileType;
import org.tinymediamanager.core.TmmResourceBundle;
import org.tinymediamanager.core.entities.MediaFile;
import org.tinymediamanager.core.movie.entities.Movie;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The class {@link MovieRenamePreflight} validates and plans a movie rename before any filesystem change is made.
 *
 * @author Manuel Laggner
 */
public final class MovieRenamePreflight {

    private MovieRenamePreflight() {
        throw new IllegalAccessError();
    }

    /**
     * A single file which will be renamed.
     *
     * @param type   the media file type
     * @param source the current absolute path
     * @param target the new absolute path
     */
    public record PlannedFile(MediaFileType type, Path source, Path target) {
    }

    /**
     * The result of planning a manual rename.
     *
     * @param problems  a list of localized problems
     * @param files     the files which would be renamed
     * @param targetDir the target movie directory or null when it cannot be determined
     */
    public record RenamePlan(List<String> problems, List<PlannedFile> files, Path targetDir) {
        public RenamePlan {
            problems = problems == null ? List.of() : List.copyOf(problems);
            files = files == null ? List.of() : List.copyOf(files);
        }
    }

    /**
     * Validate the given rename target.
     *
     * @param movie          the movie to rename
     * @param renamerProfile the renamer profile to use
     * @param target         the manually edited target or {@code null} for the standard profile rename
     * @return a list of localized problems; an empty list means the rename can be started
     */
    public static List<String> validate(Movie movie, MovieRenamerProfile renamerProfile, MovieRenameTarget target) {
        return plan(movie, renamerProfile, target).problems();
    }

    /**
     * Plan the given movie rename.
     *
     * @param movie          the movie to rename
     * @param renamerProfile the renamer profile to use
     * @param target         the manually edited target or {@code null} for the standard profile rename
     * @return the planned files and any problems
     */
    public static RenamePlan plan(Movie movie, MovieRenamerProfile renamerProfile, MovieRenameTarget target) {
        List<String> problems = new ArrayList<>();

        if (movie == null || StringUtils.isBlank(movie.getDataSource()) || movie.getMediaFiles(MediaFileType.VIDEO).isEmpty()) {
            // a selectable movie always has a data source and a video file - fail closed without a user facing error
            return new RenamePlan(List.of(), List.of(), null);
        }
        boolean manualTarget = target != null;
        Path targetDir;

        if (manualTarget) {
            Path dataSource;
            try {
                dataSource = Paths.get(movie.getDataSource()).toAbsolutePath().normalize();
                Path destination = Paths.get(target.destination());
                if (destination.isAbsolute()) {
                    problems.add(getString("movie.rename.manual.error.invalidfolder", target.destination()));
                    return new RenamePlan(problems, List.of(), null);
                }
                targetDir = dataSource.resolve(destination).normalize();
                if (!targetDir.startsWith(dataSource)) {
                    problems.add(getString("movie.rename.manual.error.invalidfolder", target.destination()));
                    return new RenamePlan(problems, List.of(), null);
                }
            } catch (InvalidPathException e) {
                problems.add(getString("movie.rename.manual.error.invalidfolder", target.destination()));
                return new RenamePlan(problems, List.of(), null);
            }

            Path currentMovieDir = movie.getPathNIO().toAbsolutePath().normalize();
            if (targetDir.equals(dataSource) && !targetDir.equals(currentMovieDir)) {
                problems.add(getString("movie.rename.manual.error.invalidfolder", target.destination()));
                return new RenamePlan(problems, List.of(), targetDir);
            }
            if (targetDir.startsWith(currentMovieDir) && !targetDir.equals(currentMovieDir)) {
                // a folder cannot be moved into one of its own subfolders
                problems.add(getString("movie.rename.manual.error.invalidfolder", target.destination()));
                return new RenamePlan(problems, List.of(), targetDir);
            }

            if (StringUtils.isBlank(target.videoBasename()) && !movie.isDisc()) {
                problems.add(TmmResourceBundle.getString("movie.rename.manual.error.nofilename"));
                return new RenamePlan(problems, List.of(), targetDir);
            }

            if (!MovieRenamer.canRenameMovieFolder(movie, targetDir, renamerProfile, true)) {
                problems.add(getString("movie.rename.manual.error.folderexists", targetDir.toString()));
            }
        } else {
            targetDir = MovieRenamer.getTargetMovieDir(movie, renamerProfile, null);
        }

        String oldVideoBasename = MovieRenamer.getOldVideoBasename(movie);
        String newVideoBasename = MovieRenamer.getNewVideoBasename(movie, renamerProfile, target);

        Map<Path, PlannedFile> plannedFiles = new LinkedHashMap<>();

        // use the same file selection as MovieRenamer.renameMovie
        List<MediaFile> filesToRename = MovieRenamer.getMediaFilesToRename(movie);

        for (MediaFile mediaFile : filesToRename) {
            if (mediaFile == null) {
                continue;
            }
            Path sourcePath = mediaFile.getFileAsPath().toAbsolutePath().normalize();
            boolean useOldBasename = !MovieRenamer.isArtworkType(mediaFile.getType()) && mediaFile.getType() != MediaFileType.VIDEO
                    && mediaFile.getType() != MediaFileType.NFO;
            String oldBasename = useOldBasename ? oldVideoBasename : "";
            List<MediaFile> generated = MovieRenamer.generateFilename(movie, new MediaFile(mediaFile), newVideoBasename, oldBasename, renamerProfile,
                    manualTarget ? targetDir : null);
            for (MediaFile output : generated) {
                Path outputPath = output.getFileAsPath().toAbsolutePath().normalize();
                PlannedFile existing = plannedFiles.get(outputPath);
                if (existing != null) {
                    if (!isSameFile(existing.source(), sourcePath)) {
                        problems.add(getString("movie.rename.manual.error.duplicate", outputPath.toString()));
                    }
                } else {
                    plannedFiles.put(outputPath, new PlannedFile(output.getType(), sourcePath, outputPath));
                }
            }
        }

        if (manualTarget) {
            for (PlannedFile plannedFile : plannedFiles.values()) {
                Path outputPath = plannedFile.target();
                if (!Files.exists(outputPath) || isSameFile(outputPath, plannedFile.source())) {
                    continue;
                }

                if (plannedFile.type() == MediaFileType.VIDEO) {
                    problems.add(getString("movie.rename.manual.error.videoexists", outputPath.toString()));
                } else if (plannedFile.type() == MediaFileType.SUBTITLE) {
                    problems.add(getString("movie.rename.manual.error.subtitleexists", outputPath.toString()));
                }
            }
        }

        return new RenamePlan(problems, List.copyOf(plannedFiles.values()), targetDir);
    }

    /**
     * Get and format a localized message.
     *
     * @param key  the resource bundle key
     * @param args the format arguments
     * @return the formatted message
     */
    private static String getString(String key, Object... args) {
        return String.format(TmmResourceBundle.getString(key), args);
    }

    /**
     * Check whether the two paths point to the same file.
     *
     * @param first  the first path
     * @param second the second path
     * @return true when both paths point to the same file
     */
    private static boolean isSameFile(Path first, Path second) {
        if (first == null || second == null) {
            return false;
        }
        if (first.equals(second)) {
            return true;
        }
        try {
            return Files.exists(first) && Files.exists(second) && Files.isSameFile(first, second);
        } catch (IOException e) {
            return false;
        }
    }
}
