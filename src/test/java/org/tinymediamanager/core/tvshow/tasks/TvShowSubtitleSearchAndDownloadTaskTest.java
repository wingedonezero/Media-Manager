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
package org.tinymediamanager.core.tvshow.tasks;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.tinymediamanager.core.TmmResourceBundle;
import org.tinymediamanager.core.threading.TmmTaskHandle;
import org.tinymediamanager.core.threading.TmmTaskListener;
import org.tinymediamanager.core.threading.TmmTaskManager;
import org.tinymediamanager.core.tvshow.BasicTvShowTest;
import org.tinymediamanager.core.tvshow.TvShowModuleManager;
import org.tinymediamanager.core.tvshow.entities.TvShow;
import org.tinymediamanager.core.tvshow.entities.TvShowEpisode;
import org.tinymediamanager.scraper.MediaProviderInfo;
import org.tinymediamanager.scraper.MediaScraper;
import org.tinymediamanager.scraper.ScraperType;
import org.tinymediamanager.scraper.SubtitleSearchAndScrapeOptions;
import org.tinymediamanager.scraper.SubtitleSearchResult;
import org.tinymediamanager.scraper.entities.MediaLanguages;
import org.tinymediamanager.scraper.exceptions.MissingIdException;
import org.tinymediamanager.scraper.exceptions.ScrapeException;
import org.tinymediamanager.scraper.interfaces.ITvShowSubtitleProvider;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

/**
 * The class {@link TvShowSubtitleSearchAndDownloadTaskTest} checks the subtitle selection logic of the {@link TvShowSubtitleSearchAndDownloadTask}
 * (hash match vs. best match). A fake subtitle provider is used, so no network access happens beside the local {@link MockWebServer}. The downloads
 * are observed via the task events of the {@link TmmTaskManager}, which are emitted independently of the license state of the installation.
 */
public class TvShowSubtitleSearchAndDownloadTaskTest extends BasicTvShowTest {
  private static final String       ORIGINAL_FILENAME = "Subtitle.Show.S01E01.mkv";

  private final List<TmmTaskHandle> taskEvents        = new CopyOnWriteArrayList<>();
  private final TmmTaskListener     listener          = taskEvents::add;

  private MockWebServer             server;

  /**
   * Starts the local web server and registers the task listener.
   *
   * @throws Exception
   *           thrown if the web server could not be started
   */
  @Before
  public void startServer() throws Exception {
    server = new MockWebServer();
    server.start();
    TmmTaskManager.getInstance().addTaskListener(listener);
  }

  /**
   * Removes the task listener and stops the local web server.
   *
   * @throws Exception
   *           thrown if the web server could not be stopped
   */
  @After
  public void stopServer() throws Exception {
    TmmTaskManager.getInstance().removeTaskListener(listener);
    server.shutdown();
  }

  /**
   * Tests that nothing is downloaded when there is no hash match and the force best match flag is not set.
   *
   * @throws Exception
   *           thrown on I/O errors
   */
  @Test
  public void noHashMatchAndNoForceBestMatchDownloadsNothing() throws Exception {
    TvShowEpisode episode = prepareEpisode();

    newTask(episode, List.of(result(0.9f, "Subtitle.Show.S01E01")), false).run();

    assertThat(subtitleDownloadCount()).isZero();
  }

  /**
   * Tests that the best matching subtitle is downloaded when the force best match flag is set and no hash match is available.
   *
   * @throws Exception
   *           thrown on I/O errors
   */
  @Test
  public void forceBestMatchDownloadsBestMatchWithoutHashMatch() throws Exception {
    TvShowEpisode episode = prepareEpisode();

    newTask(episode, List.of(result(0.9f, "Subtitle.Show.S01E01")), true).run();

    assertThat(subtitleDownloadCount()).isEqualTo(1);
  }

  /**
   * Tests that a hash matched subtitle is downloaded regardless of the force best match flag.
   *
   * @throws Exception
   *           thrown on I/O errors
   */
  @Test
  public void hashMatchedSubtitleIsDownloadedRegardlessOfFlag() throws Exception {
    TvShowEpisode episode = prepareEpisode();

    newTask(episode, List.of(result(1.0f, "some.other.release")), false).run();

    assertThat(subtitleDownloadCount()).isEqualTo(1);
  }

  /**
   * Tests that nothing is downloaded when the search does not return any result.
   *
   * @throws Exception
   *           thrown on I/O errors
   */
  @Test
  public void emptySearchResultsDownloadNothing() throws Exception {
    TvShowEpisode episode = prepareEpisode();

    newTask(episode, List.of(), true).run();

    assertThat(subtitleDownloadCount()).isZero();
  }

  private TvShowEpisode prepareEpisode() throws Exception {
    createFakeShow("Subtitle Show");

    TvShow show = TvShowModuleManager.getInstance()
        .getTvShowList()
        .getTvShows()
        .stream()
        .filter(s -> "Subtitle Show".equals(s.getTitle()))
        .findFirst()
        .orElseThrow();

    // avoid a lookup of the IMDb id via TheTVDB during the subtitle search
    show.setImdbId("tt1234567");

    Path folder = Path.of(show.getPath());
    Files.createDirectories(folder);

    TvShowEpisode episode = show.getEpisodes().get(0);
    episode.setPath(folder.toString());
    episode.setOriginalFilename(ORIGINAL_FILENAME);

    return episode;
  }

  private SubtitleSearchResult result(float score, String releaseName) {
    SubtitleSearchResult result = new SubtitleSearchResult("fakesub", score);
    result.setReleaseName(releaseName);
    result.setStackCount(1);
    result.setUrl(() -> server.url("/subtitle.srt").toString());
    return result;
  }

  private TvShowSubtitleSearchAndDownloadTask newTask(TvShowEpisode episode, List<SubtitleSearchResult> results, boolean forceBestMatch) {
    server.enqueue(new MockResponse().setBody("1\n00:00:00,000 --> 00:00:01,000\nTest\n"));

    MediaScraper scraper = new MediaScraper(ScraperType.TVSHOW_SUBTITLE, new FakeSubtitleProvider(results));
    TvShowSubtitleSearchAndDownloadTask task = new TvShowSubtitleSearchAndDownloadTask(List.of(episode), List.of(scraper), MediaLanguages.en);
    task.setForceBestMatch(forceBestMatch);
    return task;
  }

  private long subtitleDownloadCount() {
    String taskName = TmmResourceBundle.getString("subtitle.downloading");
    // the manager fires several events (queued/started/finished) for the same task handle - count the task only once
    return taskEvents.stream().filter(task -> taskName.equals(task.getTaskName())).distinct().count();
  }

  /**
   * A simple subtitle provider for TV shows returning the given search results.
   */
  private static final class FakeSubtitleProvider implements ITvShowSubtitleProvider {
    private final List<SubtitleSearchResult> results;

    private FakeSubtitleProvider(List<SubtitleSearchResult> results) {
      this.results = results;
    }

    @Override
    public MediaProviderInfo getProviderInfo() {
      return new MediaProviderInfo("fakesub", "tvshow_subtitle", "FakeSubtitles", "test provider");
    }

    @Override
    public boolean isFeatureEnabled() {
      return true;
    }

    @Override
    public boolean isActive() {
      return true;
    }

    @Override
    public List<SubtitleSearchResult> search(SubtitleSearchAndScrapeOptions options) throws ScrapeException, MissingIdException {
      // the task sorts the returned list - so hand out a mutable copy
      return new ArrayList<>(results);
    }
  }
}
