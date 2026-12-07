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
package org.tinymediamanager.scraper.http;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.apache.commons.io.input.NullInputStream;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.SystemUtils;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tinymediamanager.Globals;
import org.tinymediamanager.scraper.exceptions.HttpException;
import org.tinymediamanager.scraper.util.Pair;
import org.tinymediamanager.scraper.util.UrlUtil;

import okhttp3.Headers;

/**
 * The class {@link BrowserUrl} fetches URL content through a headless browser and returns the rendered DOM as HTML.
 * <p>
 * This implementation mirrors the {@link Url} contract but executes the request in a headless browser to support pages that need JavaScript execution
 * before content extraction.
 * </p>
 *
 * @author Manuel Laggner
 */
public class BrowserUrl extends Url {
  private static final Logger        LOGGER                 = LoggerFactory.getLogger(BrowserUrl.class);
  private static final int           TIMEOUT_SEC            = 30;
  private static final int           CHALLENGE_TIMEOUT_SEC  = 90;
  private static final int           WAIT_POLL_MS           = 250;

  /** limits the number of concurrently running browser instances (matches the poster + still_frame artwork pair) */
  private static final Semaphore     BROWSER_PERMITS        = new Semaphore(2);

  /** logs the first browser initialization problem only once per JVM */
  private static final AtomicBoolean SESSION_WARNING_LOGGED = new AtomicBoolean(false);

  /** script which gets evaluated in every new document before the page scripts run */
  static final String                INIT_SCRIPT            = loadInitScript();

  private String                     usedUserAgent          = "";

  /**
   * Instantiates a new browser url.
   *
   * @param url
   *          the url to fetch
   * @throws MalformedURLException
   *           if the URL is malformed
   */
  public BrowserUrl(String url) throws MalformedURLException {
    super(url);
  }

  /**
   * Gets the input stream using a headless browser.
   *
   * @return the input stream containing the rendered HTML
   * @throws IOException
   *           Signals that an I/O exception has occurred
   * @throws InterruptedException
   *           Signals that the thread has been interrupted
   */
  @Override
  public InputStream getInputStream() throws IOException, InterruptedException {
    return getInputStream(false);
  }

  /**
   * Gets the input stream using a headless browser.
   *
   * @param headRequest
   *          if {@code true}, only metadata is fetched and an empty stream is returned
   * @return the rendered HTML as stream or an empty stream for HEAD requests
   * @throws IOException
   *           Signals that an I/O exception has occurred
   * @throws InterruptedException
   *           Signals that the thread has been interrupted
   */
  @Override
  public InputStream getInputStream(boolean headRequest) throws IOException, InterruptedException {
    WebDriver browserDriver = null;

    if (!BROWSER_PERMITS.tryAcquire(60, TimeUnit.SECONDS)) {
      throw new IOException("Could not fetch URL via browser: browser engine is busy");
    }
    try {
      ChromeDriver chromeDriver = new ChromeDriver(createChromeOptions());
      // assign immediately, so the driver gets closed even if one of the following steps fails
      browserDriver = chromeDriver;
      logBrowserVersion(chromeDriver);

      // always use the same user agent as the http client, otherwise a harvested token would not be valid for both
      usedUserAgent = StringUtils.defaultIfBlank(getRequestHeader(USER_AGENT), UrlUtil.generateUA());
      browserDriver.manage().timeouts().pageLoadTimeout(Duration.ofSeconds(TIMEOUT_SEC));

      // prepare the browser session before the first navigation
      applyUserAgentOverride(chromeDriver, usedUserAgent);
      applyInitScript(chromeDriver);

      // seed known cookies before the first navigation
      boolean cookiesSeeded = seedCookiesIntoBrowser(chromeDriver);

      browserDriver.get(url);
      waitForDocumentReady(browserDriver);

      if (cookiesSeeded && isChallengePage(browserDriver)) {
        // a stale/invalid seeded token can keep us in a challenge loop - drop all cookies and retry with a fresh session
        if (Globals.isDebug()) {
          LOGGER.debug("challenge page detected although cookies were seeded - retrying with a fresh browser session");
        }
        if (clearBrowserCookies(chromeDriver)) {
          browserDriver.get(url);
          waitForDocumentReady(browserDriver);
        }
      }

      waitForChallengePageToFinish(browserDriver);

      responseCode = 200;
      responseMessage = "OK";
      responseCharset = StandardCharsets.UTF_8;
      responseContentType = "text/html; charset=UTF-8";
      headersResponse = extractCookieHeaders(browserDriver);

      if (headRequest) {
        responseContentLength = -1;
        return new NullInputStream(0);
      }

      String pageSource = String.valueOf(browserDriver.getPageSource());
      byte[] content = pageSource.getBytes(StandardCharsets.UTF_8);
      responseContentLength = content.length;

      return new ByteArrayInputStream(content);
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw e;
    }
    catch (WebDriverException e) {
      responseCode = 0;
      responseMessage = StringUtils.defaultIfBlank(e.getMessage(), "Browser request failed");
      throw new HttpException(url, responseMessage);
    }
    catch (Exception e) {
      responseCode = 0;
      responseMessage = StringUtils.defaultIfBlank(e.getMessage(), "Browser request failed");
      throw new IOException("Could not fetch URL via browser: " + responseMessage, e);
    }
    finally {
      if (browserDriver != null) {
        try {
          browserDriver.quit();
        }
        catch (Exception e) {
          LOGGER.debug("Could not close browser driver", e);
        }
      }
      BROWSER_PERMITS.release();
    }
  }

  /**
   * Gets the user agent which was applied to the browser session.
   *
   * @return the applied user agent
   */
  public String getUsedUserAgent() {
    return usedUserAgent;
  }

  /**
   * Loads the initialization script from the resources and decodes it.
   *
   * @return the decoded script or an empty string if it could not be loaded
   */
  private static String loadInitScript() {
    try (InputStream is = BrowserUrl.class.getResourceAsStream("/org/tinymediamanager/scraper/http/init.dat")) {
      if (is == null) {
        LOGGER.warn("could not find the initialization script");
        return "";
      }
      String encodedScript = new String(is.readAllBytes(), StandardCharsets.UTF_8).trim();
      return new String(Base64.getDecoder().decode(encodedScript), StandardCharsets.UTF_8);
    }
    catch (Exception e) {
      LOGGER.warn("could not load the initialization script - '{}'", e.getMessage());
      return "";
    }
  }

  private ChromeOptions createChromeOptions() {
    ChromeOptions options = new ChromeOptions();
    options.addArguments("--headless=new");
    options.addArguments("--disable-gpu");
    options.addArguments("--no-sandbox");
    options.addArguments("--disable-dev-shm-usage");
    options.addArguments("--disable-extensions");
    options.addArguments("--disable-popup-blocking");
    options.addArguments("--disable-notifications");
    options.addArguments("--disable-infobars");
    options.addArguments("--disable-blink-features=AutomationControlled");
    options.addArguments("--window-size=1920,1080");

    String userAgent = getRequestHeader(USER_AGENT);
    if (StringUtils.isNotBlank(userAgent)) {
      options.addArguments("--user-agent=" + userAgent);
    }

    // do not let chromedriver announce the browser as automated
    options.setExperimentalOption("excludeSwitches", List.of("enable-automation"));
    options.setExperimentalOption("useAutomationExtension", false);

    return options;
  }

  private void logBrowserVersion(ChromeDriver chromeDriver) {
    if (!Globals.isDebug()) {
      return;
    }

    try {
      Map<String, Object> version = chromeDriver.executeCdpCommand("Browser.getVersion", Map.of());
      LOGGER.debug("browser engine reports version '{}' with user agent '{}'", version.get("product"), version.get("userAgent"));
    }
    catch (Exception e) {
      LOGGER.debug("could not determine the browser version - {}", e.getMessage());
    }
  }

  /**
   * Logs the first browser initialization problem only once per JVM, so systematic CDP failures are still visible in the logs.
   *
   * @param message
   *          the problem description
   * @param e
   *          the causing exception
   */
  private void logSessionWarning(String message, Exception e) {
    if (SESSION_WARNING_LOGGED.compareAndSet(false, true)) {
      LOGGER.warn("{} - '{}'", message, e.getMessage());
    }
  }

  /**
   * Overrides the user agent together with its client hint metadata.<br>
   * The user agent string stays the one generated for the http client, so that the client hints and navigator.userAgentData match it.
   *
   * @param chromeDriver
   *          the browser to apply the override to
   * @param userAgent
   *          the user agent to apply
   */
  private void applyUserAgentOverride(ChromeDriver chromeDriver, String userAgent) {
    if (StringUtils.isBlank(userAgent)) {
      return;
    }

    String fullVersion = StringUtils.substringBetween(userAgent, "Chrome/", " ");
    if (StringUtils.isBlank(fullVersion)) {
      return;
    }

    try {
      Map<String, Object> parameters = Map.of("userAgent", userAgent, "platform", getNavigatorPlatform(), "userAgentMetadata",
          createUserAgentMetadata(fullVersion));
      chromeDriver.executeCdpCommand("Emulation.setUserAgentOverride", parameters);
    }
    catch (Exception e) {
      logSessionWarning("could not override the user agent", e);
    }
  }

  private String getNavigatorPlatform() {
    if (SystemUtils.IS_OS_MAC) {
      return "MacIntel";
    }
    if (SystemUtils.IS_OS_WINDOWS) {
      return "Win32";
    }
    return "Linux x86_64";
  }

  static Map<String, Object> createUserAgentMetadata(String fullVersion) {
    String majorVersion = StringUtils.substringBefore(fullVersion, ".");
    String platform;
    String platformVersion;
    String architecture;

    if (SystemUtils.IS_OS_MAC) {
      platform = "macOS";
      platformVersion = System.getProperty("os.version", "");
      architecture = Strings.CS.contains(System.getProperty("os.arch", ""), "aarch64") ? "arm" : "x86";
    }
    else if (SystemUtils.IS_OS_WINDOWS) {
      // java cannot distinguish windows 10 from 11 - windows 11 is the common value nowadays (15.0.0, while windows 10 reports 10.0.0)
      platform = "Windows";
      platformVersion = "15.0.0";
      architecture = "x86";
    }
    else {
      platform = "Linux";
      platformVersion = StringUtils.substringBefore(System.getProperty("os.version", ""), "-");
      architecture = "x86";
    }

    // mirror the GREASE brand a real chrome reports
    List<Map<String, String>> brands = List.of(Map.of("brand", "Not_A Brand", "version", "24"), Map.of("brand", "Chromium", "version", majorVersion),
        Map.of("brand", "Google Chrome", "version", majorVersion));
    List<Map<String, String>> fullVersionList = List.of(Map.of("brand", "Not_A Brand", "version", "24.0.0.0"),
        Map.of("brand", "Chromium", "version", fullVersion), Map.of("brand", "Google Chrome", "version", fullVersion));

    Map<String, Object> metadata = new HashMap<>();
    metadata.put("brands", brands);
    metadata.put("fullVersionList", fullVersionList);
    metadata.put("fullVersion", fullVersion);
    metadata.put("platform", platform);
    metadata.put("platformVersion", platformVersion);
    metadata.put("architecture", architecture);
    metadata.put("model", "");
    metadata.put("mobile", false);
    metadata.put("bitness", "64");
    metadata.put("wow64", false);
    return metadata;
  }

  /**
   * Evaluates the initialization script in every new document.
   *
   * @param chromeDriver
   *          the browser to apply the script to
   */
  private void applyInitScript(ChromeDriver chromeDriver) {
    try {
      chromeDriver.executeCdpCommand("Page.enable", Map.of());
      chromeDriver.executeCdpCommand("Page.addScriptToEvaluateOnNewDocument", Map.of("source", INIT_SCRIPT));
    }
    catch (Exception e) {
      logSessionWarning("could not apply the initialization script", e);
    }
  }

  private boolean clearBrowserCookies(ChromeDriver chromeDriver) {
    try {
      chromeDriver.executeCdpCommand("Network.clearBrowserCookies", Map.of());
      return true;
    }
    catch (Exception e) {
      if (Globals.isDebug()) {
        LOGGER.debug("could not clear the browser cookies - {}", e.getMessage());
      }
      return false;
    }
  }

  private String getRequestHeader(String name) {
    for (Pair<String, String> header : headersRequest) {
      if (name.equalsIgnoreCase(header.first())) {
        return header.second();
      }
    }
    return null;
  }

  /**
   * Seeds the cookies from the request headers into the browser session before the first navigation, so the first request already carries them.
   *
   * @param chromeDriver
   *          the browser to seed the cookies into
   * @return true if at least one cookie has been seeded
   */
  private boolean seedCookiesIntoBrowser(ChromeDriver chromeDriver) {
    String cookieHeader = getRequestHeader("Cookie");
    if (StringUtils.isBlank(cookieHeader)) {
      return false;
    }

    List<Map<String, Object>> cookies = new ArrayList<>();
    for (Pair<String, String> cookie : parseCookiePairs(cookieHeader)) {
      // the target url is used to derive domain, path and secure flag of the cookie
      cookies.add(Map.of("name", cookie.first(), "value", cookie.second(), "url", url));
    }
    if (cookies.isEmpty()) {
      return false;
    }

    try {
      chromeDriver.executeCdpCommand("Network.enable", Map.of());
      chromeDriver.executeCdpCommand("Network.setCookies", Map.of("cookies", cookies));
      chromeDriver.executeCdpCommand("Network.disable", Map.of());
      if (Globals.isDebug()) {
        LOGGER.debug("seeded {} cookie(s) into the browser session", cookies.size());
      }
      return true;
    }
    catch (Exception e) {
      // best effort only - continue without cookies, the challenge handling will take care of that
      if (Globals.isDebug()) {
        LOGGER.debug("could not seed cookies into the browser session - {}", e.getMessage());
      }
      return false;
    }
  }

  /**
   * Parses a cookie header value into a list of single cookie name/value pairs.
   *
   * @param cookieHeader
   *          the cookie header value (e.g. {@code name1=value1; name2=value2})
   * @return the parsed cookie pairs; empty if nothing could be parsed
   */
  static List<Pair<String, String>> parseCookiePairs(String cookieHeader) {
    List<Pair<String, String>> cookies = new ArrayList<>();

    if (StringUtils.isBlank(cookieHeader)) {
      return cookies;
    }

    for (String entry : cookieHeader.split(";")) {
      String trimmed = entry.trim();
      int separator = trimmed.indexOf('=');
      if (separator <= 0) {
        continue;
      }

      String name = trimmed.substring(0, separator).trim();
      String value = trimmed.substring(separator + 1).trim();
      if (StringUtils.isBlank(name)) {
        continue;
      }

      cookies.add(new Pair<>(name, value));
    }

    return cookies;
  }

  private Headers extractCookieHeaders(WebDriver browserDriver) {
    Headers.Builder builder = new Headers.Builder();

    try {
      // Get all cookies from the page
      String cookies = browserDriver.manage()
          .getCookies()
          .stream()
          .map(cookie -> cookie.getName() + "=" + cookie.getValue())
          .reduce("", (a, b) -> StringUtils.isBlank(a) ? b : a + "; " + b);

      if (StringUtils.isNotBlank(cookies)) {
        builder.add("Cookie", cookies);
      }
    }
    catch (Exception e) {
      LOGGER.debug("Error extracting cookies from page: {}", e.getMessage());
    }

    return builder.build();
  }

  private void waitForDocumentReady(WebDriver browserDriver) throws IOException, InterruptedException {
    JavascriptExecutor js = (JavascriptExecutor) browserDriver;

    waitUntil(() -> "complete".equals(js.executeScript("return document.readyState")), Duration.ofSeconds(TIMEOUT_SEC),
        "document ready state to be complete");
  }

  private void waitForChallengePageToFinish(WebDriver browserDriver) throws IOException, InterruptedException {
    if (!isChallengePage(browserDriver)) {
      return;
    }

    String title = String.valueOf(browserDriver.getTitle());
    if (Globals.isDebug()) {
      String currentUrl = String.valueOf(browserDriver.getCurrentUrl());
      String pageSource = String.valueOf(browserDriver.getPageSource());
      boolean captcha = StringUtils.containsIgnoreCase(pageSource, "awswafcaptcha") || StringUtils.containsIgnoreCase(pageSource, "aws-waf-captcha")
          || StringUtils.containsIgnoreCase(pageSource, "captcha-container");
      LOGGER.debug("challenge page detected - title '{}', url '{}', captcha: {}", title, currentUrl, captcha);
      LOGGER.debug("challenge page source (abbreviated): {}", StringUtils.abbreviate(pageSource, 1000));
    }

    final int[] stablePolls = { 0 };

    waitUntil(() -> {
      if (isChallengePage(browserDriver)) {
        stablePolls[0] = 0;
        return false;
      }

      stablePolls[0]++;
      return stablePolls[0] >= 5;
    }, Duration.ofSeconds(CHALLENGE_TIMEOUT_SEC), "challenge page to finish (" + title + ")");
  }

  private boolean isChallengePage(WebDriver browserDriver) {
    String currentUrl = String.valueOf(browserDriver.getCurrentUrl()).toLowerCase(Locale.ROOT);
    if (currentUrl.contains("challenge") || currentUrl.contains("interstitial") || currentUrl.contains("captcha") || currentUrl.contains("bot")) {
      return true;
    }

    String title = String.valueOf(browserDriver.getTitle()).toLowerCase(Locale.ROOT);
    if (title.contains("just a moment") || title.contains("checking") || title.contains("verify") || title.contains("captcha")) {
      return true;
    }

    // only serialize the DOM when the cheap checks did not match
    String pageSource = String.valueOf(browserDriver.getPageSource()).toLowerCase(Locale.ROOT);
    return pageSource.contains("javascript is disabled") || pageSource.contains("cf-challenge") || pageSource.contains("g-recaptcha")
        || pageSource.contains("hcaptcha") || pageSource.contains("challenge-running") || pageSource.contains("bot challenge");
  }

  private void waitUntil(BooleanSupplier condition, Duration timeout, String description) throws IOException, InterruptedException {
    Instant deadline = Instant.now().plus(timeout);
    Throwable lastError = null;

    while (Instant.now().isBefore(deadline)) {
      try {
        if (condition.getAsBoolean()) {
          return;
        }
      }
      catch (Exception e) {
        lastError = e;
      }

      Thread.sleep(WAIT_POLL_MS);
    }

    if (lastError != null) {
      throw new IOException("Timed out waiting for " + description + " - " + lastError.getMessage());
    }

    throw new IOException("Timed out waiting for " + description);
  }
}
