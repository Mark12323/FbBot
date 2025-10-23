package org.example;

import io.github.bonigarcia.wdm.WebDriverManager;
import org.openqa.selenium.*;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import okhttp3.*;
import org.json.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class FacebookBot2 {
    // Configuration
    private static final Logger logger = LoggerFactory.getLogger(FacebookBot2.class);
    private WebDriver driver;
    private WebDriverWait wait;
    private static final String OPENAI_API_KEY = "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"; // Use environment variable
    private static final int MAX_DAILY_INTERACTIONS = 70;
    private static final Duration NEW_POST_THRESHOLD = Duration.ofHours(18);
    private static final String[] KEYWORDS = {"help", "advice", "?", "diet", "weight", "pain", "tips", "similar experience", "symptoms", "food", "aching", "success stories"};
    private static final Path LOG_FILE = Paths.get("bot_interactions.log");
    private static final Path PROCESSED_POSTS_FILE = Paths.get("processed_posts.txt");
    private static final String POST_CONTAINER_XPATH = "//div[contains(@class, 'x1yztbdb') and .//span[text()='Like'] and .//span[text()='Comment']]";
    // Comment Button Selectors
    private static final String COMMENT_BUTTON_XPATH = "//span[text()='Comment']";
    // Comment Text Area Selectors
    private static final String COMMENT_TEXTAREA_XPATH = "//div[@contenteditable='true']";
    private static volatile boolean isBotRunning = false;
    // State tracking
    private static int totalInteractionsToday = 0;
    private static Set<String> processedPosts = loadProcessedPosts();


    public static void main(String[] args) {
        // Check for manual ChromeDriver
        String chromeDriverPath = "C:\\chromedriver\\chromedriver.exe";
        if (new File(chromeDriverPath).exists()) {
            System.setProperty("webdriver.chrome.driver", chromeDriverPath);
            System.out.println("[INFO] Using manual ChromeDriver at: " + chromeDriverPath);
        } else {
            System.setProperty("webdriver.chrome.logfile", "chromedriver.log");
            System.setProperty("webdriver.chrome.verboseLogging", "true");

            try {
                WebDriverManager.chromedriver()
                        .driverVersion("123.0.6312.122")
                        .browserVersion("123.0.6312.124")
                        .avoidBrowserDetection()
                        .avoidOutputTree()
                        .setup();
                WebDriverManager.chromedriver().clearResolutionCache();
                WebDriverManager.chromedriver().setup();
            } catch (Exception e) {
                System.err.println("WebDriverManager setup failed: " + e.getMessage());
                System.err.println("Please manually download ChromeDriver 123.0.6312.122 from https://chromedriver.storage.googleapis.com/index.html?path=123.0.6312.122/");
                System.exit(1);
            }
        }

        ChromeOptions options = new ChromeOptions();
        options.addArguments(
                "--disable-notifications",
                "--disable-blink-features=AutomationControlled",
                "--no-sandbox",
                "--disable-dev-shm-usage",
                "--remote-allow-origins=*",
                "--user-agent=Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36",
                "--window-size=1920,1080",
                "--disable-extensions"
        );
        options.setExperimentalOption("excludeSwitches", Collections.singletonList("enable-automation"));
        options.setExperimentalOption("useAutomationExtension", false);

        System.setProperty("webdriver.chrome.silentOutput", "true");
        java.util.logging.Logger.getLogger("org.openqa.selenium").setLevel(java.util.logging.Level.OFF);

        final WebDriver[] driver = {new ChromeDriver(options)};

        try {
            // Attempt login
            try {
                loginToFacebook(driver[0], "markintospave@gmail.com", "1@Markinto@1");
            } catch (Exception e) {
                System.err.println("[ERROR] Login failed: " + e.getMessage());
                driver[0].quit();
                System.exit(1);
            }
            System.out.println("[INFO] Login successful!");

            // Fetch group URLs
            System.out.println("[DEBUG] Fetching group URLs...");
            List<String> groupUrls = fetchGroupUrls(driver[0]);
            System.out.println("[DEBUG] Found " + groupUrls.size() + " groups: " + groupUrls);

            if (groupUrls.isEmpty()) {
                System.err.println("[ERROR] No groups found, exiting...");
                driver[0].quit();
                System.exit(1);
            }

            ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
            scheduler.scheduleAtFixedRate(() -> {
                System.out.println("\n=== SCHEDULER RUN START ===");
                System.out.println("Interactions today: " + totalInteractionsToday + "/" + MAX_DAILY_INTERACTIONS);

                if (isBotRunning) {
                    System.out.println("Previous execution still running - skipping");
                    return;
                }

                isBotRunning = true;
                try {
                    // Verify session before processing groups
                    if (!isSessionValid(driver[0])) {
                        System.out.println("[DEBUG] Session invalid, reinitializing WebDriver...");
                        driver[0].quit();
                        driver[0] = initializeWebDriver();
                        loginToFacebook(driver[0], "FACEBOOK_EMAIL", "FACEBOOK_PASSWORD");
                    }

                    checkGroups(driver, groupUrls);
                } catch (Exception e) {
                    System.err.println("[ERROR] Scheduler error: " + e.getMessage());
                    e.printStackTrace();
                } finally {
                    isBotRunning = false;
                }

                if (totalInteractionsToday >= MAX_DAILY_INTERACTIONS) {
                    System.out.println("Max interactions reached - shutting down");
                    scheduler.shutdown();
                }

                System.out.println("=== SCHEDULER RUN COMPLETE ===\n");
            }, 0, 5, TimeUnit.MINUTES);

            while (!scheduler.isTerminated()) {
                Thread.sleep(30000);
            }
        } catch (Exception e) {
            System.err.println("Fatal error: " + e.getMessage());
            e.printStackTrace();
        } finally {
            driver[0].quit();
            saveProcessedPosts();
            System.out.println("Final count: " + totalInteractionsToday + "/" + MAX_DAILY_INTERACTIONS);
        } 
    }

    private static void checkGroups(WebDriver[] driver, List<String> groupUrls) {
        for (String groupUrl : groupUrls) {
            if (totalInteractionsToday >= MAX_DAILY_INTERACTIONS) {
                System.out.println("Reached max interactions for today");
                break;
            }

            System.out.println("\n=== PROCESSING GROUP: " + groupUrl + " ===");
            boolean groupProcessed = false;
            int attempts = 0;
            final int MAX_ATTEMPTS = 3;

            while (!groupProcessed && attempts < MAX_ATTEMPTS) {
                try {
                    if (!isSessionValid(driver[0])) {
                        System.out.println("Session invalid, reinitializing WebDriver...");

                        // 1. Force-quit existing driver
                        try {
                            driver[0].quit();
                        } catch (Exception e) {
                            System.err.println("Error closing old driver: " + e.getMessage());
                        }

                        // 2. Initialize new driver
                        driver[0] = initializeWebDriver();

                        // 3. Verify single window
                        if (driver[0].getWindowHandles().size() > 1) {
                            driver[0].close(); // Close extras
                        }

                        // 4. Re-login
                        loginToFacebook(driver[0], "markintospave@gmail.com", "1@Markinto@1");
                    }

                    interactWithGroup(driver[0], groupUrl);
                    groupProcessed = true;
                } catch (Exception e) {
                    attempts++;
                    System.err.println("Attempt " + attempts + "/" + MAX_ATTEMPTS +
                            " failed for group: " + e.getMessage());
                    if (attempts < MAX_ATTEMPTS) {
                        try {
                            Thread.sleep(5000);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }
            }

            if (!groupProcessed) {
                System.err.println("Failed to process group after " + MAX_ATTEMPTS + " attempts");
            }
        }
    }

    private static void interactWithGroup(WebDriver driver, String groupUrl) throws Exception {
        System.out.println("\n=== PROCESSING GROUP: " + groupUrl + " ===");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(20));
        JavascriptExecutor js = (JavascriptExecutor) driver;
        int maxAttempts = 3;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                driver.get(groupUrl);
                waitForPageLoad(driver);

                // Handle alerts after page load
                try {
                    driver.switchTo().alert().dismiss();
                    System.out.println("[DEBUG] Dismissed alert after group page load");
                } catch (NoAlertPresentException e) {
                    System.out.println("[DEBUG] No alert present after group page load");
                }

                // Remove overlays
                js.executeScript(
                        "let overlays = document.querySelectorAll('div[role=\"dialog\"], div[class*=\"popup\"], div[class*=\"cookie\"], div[class*=\"modal\"]');" +
                                "overlays.forEach(el => el.style.display = 'none');"
                );

                if (driver.getCurrentUrl().contains("login") || isActiveCaptchaPresent(driver)) {
                    throw new Exception("Session expired or CAPTCHA detected");
                }

                if (!isGroupPage(driver)) {
                    System.err.println("[ERROR] Not a valid group page: " + groupUrl);
                    return;
                }

                // Locate and select "New Posts" in dropdown
                try {
                    System.out.println("[DEBUG] Looking for post sorting dropdown...");
                    List<WebElement> mostRelevantDropdown = driver.findElements(By.xpath(
                            "//*[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'most relevant') or contains(@aria-label, 'most relevant')]"
                    ));
                    List<WebElement> recentActivityDropdown = driver.findElements(By.xpath(
                            "//*[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'recent activity') or contains(@aria-label, 'recent activity')]"
                    ));
                    List<WebElement> newPostsDropdown = driver.findElements(By.xpath(
                            "//*[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'new posts') or contains(@aria-label, 'New posts')]"
                    ));

                    if (!newPostsDropdown.isEmpty()) {
                        System.out.println("[DEBUG] 'New Posts' already selected");
                    } else if (!mostRelevantDropdown.isEmpty() || !recentActivityDropdown.isEmpty()) {
                        WebElement dropdown = !mostRelevantDropdown.isEmpty() ? mostRelevantDropdown.get(0) : recentActivityDropdown.get(0);
                        System.out.println("[DEBUG] Detected " + (!mostRelevantDropdown.isEmpty() ? "'Most Relevant'" : "'Recent Activity'") + " dropdown");
                        js.executeScript("arguments[0].scrollIntoView({block: 'center'});", dropdown);
                        wait.until(ExpectedConditions.elementToBeClickable(dropdown)).click();
                        System.out.println("[DEBUG] Clicked post sorting dropdown");

                        // Handle alerts during dropdown interaction
                        try {
                            driver.switchTo().alert().dismiss();
                            System.out.println("[DEBUG] Dismissed alert during dropdown interaction");
                        } catch (NoAlertPresentException e) {
                            // No alert, continue
                        }

                        WebElement newPostsOption = wait.until(ExpectedConditions.elementToBeClickable(
                                By.xpath("//*[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'new posts') or contains(@aria-label, 'New posts')]")
                        ));
                        js.executeScript("arguments[0].scrollIntoView({block: 'center'});", newPostsOption);
                        js.executeScript("arguments[0].click();", newPostsOption);
                        System.out.println("[DEBUG] Selected 'New Posts' option");

                        wait.until(ExpectedConditions.presenceOfElementLocated(By.xpath(POST_CONTAINER_XPATH)));
                        System.out.println("[DEBUG] Post feed reloaded with 'New Posts'");
                    } else {
                        System.out.println("[DEBUG] No recognizable sort option found, using default sorting");
                    }
                } catch (TimeoutException | NoSuchElementException e) {
                    System.out.println("[DEBUG] Failed to select 'New Posts': " + e.getMessage());
                    System.out.println("[DEBUG] Continuing with default sorting");
                }

                // Wait for posts to load
                try {
                    wait.until(ExpectedConditions.presenceOfElementLocated(By.xpath(POST_CONTAINER_XPATH)));
                } catch (TimeoutException e) {
                    System.out.println("[DEBUG] Primary post detection failed, trying fallback...");
                    try {
                        wait.until(ExpectedConditions.presenceOfElementLocated(By.xpath("//div[contains(@data-pagelet,'Feed')]")));
                    } catch (TimeoutException e2) {
                        System.out.println("[DEBUG] Using fallback post detection");
                    }
                }

                // Load posts with scrolling
                List<WebElement> posts = new ArrayList<>();
                int previousPostCount = 0;
                int unchangedCount = 0;
                final int MAX_UNCHANGED = 3;
                final int MAX_SCROLL_ATTEMPTS = 20;
                final int MIN_POSTS_REQUIRED = 10;

                for (int scrollAttempt = 1; scrollAttempt <= MAX_SCROLL_ATTEMPTS && unchangedCount < MAX_UNCHANGED; scrollAttempt++) {
                    try {
                        // Handle alerts during scrolling
                        try {
                            driver.switchTo().alert().dismiss();
                            System.out.println("[DEBUG] Dismissed alert during scroll attempt " + scrollAttempt);
                        } catch (NoAlertPresentException e) {
                            // No alert, continue
                        }

                        posts = driver.findElements(By.xpath(POST_CONTAINER_XPATH));
                        System.out.println("[DEBUG] Posts loaded: " + posts.size() + " (scroll attempt " + scrollAttempt + ")");
                        if (posts.size() >= MIN_POSTS_REQUIRED) {
                            System.out.println("[DEBUG] Reached minimum required posts: " + posts.size());
                            break;
                        }

                        if (posts.size() == previousPostCount) {
                            unchangedCount++;
                        } else {
                            unchangedCount = 0;
                            previousPostCount = posts.size();
                        }

                        try {
                            WebElement loadMoreButton = driver.findElement(By.xpath(
                                    "//span[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'see more') or contains(text(), 'load more')]"
                            ));
                            js.executeScript("arguments[0].scrollIntoView({block: 'center'});", loadMoreButton);
                            js.executeScript("arguments[0].click();", loadMoreButton);
                            System.out.println("[DEBUG] Clicked 'See More' or 'Load More' button");
                            Thread.sleep(2000);
                        } catch (NoSuchElementException e) {
                            System.out.println("[DEBUG] No 'See More' or 'Load More' button found");
                        }

                        js.executeScript("window.scrollBy(0, document.body.scrollHeight);");
                        Thread.sleep(4000 + (long) (Math.random() * 2000));
                    } catch (Exception e) {
                        System.err.println("[DEBUG] Error loading posts on scroll attempt " + scrollAttempt + ": " + e.getMessage());
                        break;
                    }
                }

                System.out.println("[DEBUG] Found " + posts.size() + " main posts");

                // Process posts
                for (int i = 0; i < posts.size(); i++) {
                    if (totalInteractionsToday >= MAX_DAILY_INTERACTIONS) {
                        System.out.println("[INFO] Reached daily interaction limit");
                        return;
                    }
                    try {
                        interactWithPost(driver, posts.get(i), i + 1);
                    } catch (Exception e) {
                        System.err.println("[DEBUG] Failed to process post #" + (i + 1) + ": " + e.getMessage());
                    }
                }

                System.out.println("[INFO] Finished processing group: " + groupUrl);
                return;

            } catch (Exception e) {
                System.err.println("[ERROR] Attempt " + attempt + "/" + maxAttempts + " failed for group: " + e.getMessage());
                if (attempt == maxAttempts) {
                    System.err.println("[ERROR] Failed to process group after " + maxAttempts + " attempts: " + groupUrl);
                    throw new Exception("Failed to process group: " + groupUrl + ": " + e.getMessage());
                }
                try {
                    driver.switchTo().alert().dismiss();
                    System.out.println("[DEBUG] Dismissed alert during group attempt " + attempt);
                } catch (NoAlertPresentException ex) {
                    // No alert, continue
                }
                Thread.sleep(3000);
            }
        }
    }

    private static void interactWithPost(WebDriver driver, WebElement post, int postIndex) {
        System.out.println("\n=== ATTEMPTING TO INTERACT WITH POST #" + postIndex + " ===");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));
        JavascriptExecutor js = (JavascriptExecutor) driver;
        int maxRetries = 3;
        final Duration POST_AGE_LIMIT = Duration.ofDays(2); // Core feature: Skip posts older than 2 days

        if (POST_CONTAINER_XPATH == null || processedPosts == null) {
            throw new IllegalStateException("Required variables (POST_CONTAINER_XPATH or processedPosts) are not initialized");
        }

        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                // Handle alerts before interaction
                try {
                    driver.switchTo().alert().dismiss();
                    System.out.println("[DEBUG] Dismissed alert for post #" + postIndex);
                } catch (NoAlertPresentException e) {
                    System.out.println("[DEBUG] No alert present for post #" + postIndex);
                }

                // Remove overlays
                js.executeScript(
                        "let overlays = document.querySelectorAll('div[role=\"dialog\"], div[class*=\"popup\"], div[class*=\"cookie\"], div[class*=\"modal\"], div[class*=\"tooltip\"]');" +
                                "overlays.forEach(el => el.style.display = 'none');"
                );

                // Re-locate post to avoid stale references
                List<WebElement> posts = driver.findElements(By.xpath(POST_CONTAINER_XPATH));
                if (posts.size() < postIndex) {
                    System.err.println("[DEBUG] ❌ Post #" + postIndex + " not found. Expected at least " + postIndex + " posts, found " + posts.size());
                    return;
                }
                WebElement currentPost = posts.get(postIndex - 1);
                post = currentPost;
                wait.until(ExpectedConditions.visibilityOf(currentPost));
                js.executeScript("arguments[0].scrollIntoView({behavior: 'smooth', block: 'center'});", post);
                highlightPost(driver, post); // Highlight without clicking
                Thread.sleep(ThreadLocalRandom.current().nextInt(2000, 4000));
                validatePostStructure(post);

                String postId = extractPostId(post);
                System.out.println("[DEBUG] Post ID: " + postId);
                if (processedPosts.contains(postId)) {
                    System.out.println("[INFO] ⏩ Already processed this post");
                    return;
                }

                LocalDateTime postTime = getPostTime(post);
                System.out.println("[DEBUG] Post time: " + postTime);
                if (postTime.isBefore(LocalDateTime.now().minus(POST_AGE_LIMIT))) {
                    System.out.println("[INFO] ⏩ Post is too old (older than 2 days)");
                    return;
                }

                String postText = cleanPostText(post);
                System.out.println("[DEBUG] Post content preview: " +
                        (postText.length() > 100 ? postText.substring(0, 100) + "..." : postText));

                if (postText.trim().isEmpty() || !containsKeyword(postText)) {
                    System.out.println("[INFO] ⏩ Empty post content or no relevant keywords");
                    return;
                }

                // Like post
                System.out.println("[DEBUG] Attempting to like post...");
                clickLikeButton(driver, post);
                Thread.sleep(ThreadLocalRandom.current().nextInt(1500, 3000));

                // Generate and post comment
                System.out.println("[DEBUG] Generating reply...");
                String reply = generateReply(postText);
                if (reply == null || reply.trim().isEmpty()) {
                    System.out.println("[INFO] ⏩ Failed to generate reply");
                    return;
                }
                final int MAX_COMMENT_LENGTH = 8000;
                if (reply.length() > MAX_COMMENT_LENGTH) {
                    System.out.println("[DEBUG] Reply exceeds " + MAX_COMMENT_LENGTH + " characters, truncating");
                    reply = reply.substring(0, MAX_COMMENT_LENGTH);
                }
                System.out.println("[DEBUG] Reply length: " + reply.length() + " characters");
                System.out.println("[DEBUG] Generated reply preview: " +
                        (reply.length() > 100 ? reply.substring(0, 100) + "..." : reply));

                System.out.println("[DEBUG] Posting reply...");
                postComment(driver, post, reply);

                recordInteraction(postId, postText, reply);
                System.out.println("[INFO] ✅ Successfully interacted with post #" + postIndex);
                Thread.sleep(ThreadLocalRandom.current().nextInt(4000, 8000));
                return;

            } catch (StaleElementReferenceException e) {
                System.err.println("[DEBUG] ❌ Stale element for post #" + postIndex + ", attempt " + attempt + "/" + maxRetries);
                if (attempt == maxRetries) {
                    System.err.println("[ERROR] ❌ Max retries reached for post #" + postIndex);
                    return;
                }
            } catch (IndexOutOfBoundsException e) {
                System.err.println("[DEBUG] ❌ Post #" + postIndex + " not found in current DOM, attempt " + attempt + ": " + e.getMessage());
                if (attempt == maxRetries) {
                    System.err.println("[ERROR] ❌ Failed to locate post #" + postIndex + " after " + maxRetries + " attempts");
                    return;
                }
            } catch (Exception e) {
                System.err.println("[DEBUG] ❌ Failed to process post #" + postIndex + ", attempt " + attempt + ": " + e.getMessage());
                if (attempt == maxRetries) {
                    System.err.println("[ERROR] ❌ Failed to process post #" + postIndex + " after " + maxRetries + " attempts");
                    return;
                }
                try {
                    driver.switchTo().alert().dismiss();
                    System.out.println("[DEBUG] Dismissed alert during post attempt " + attempt);
                } catch (NoAlertPresentException ignored) {
                    // No alert, continue
                }
            }
            try {
                Thread.sleep(2000); // Increased wait for DOM stability
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
    }    private static void postComment(WebDriver driver, WebElement post, String comment) throws Exception {
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(20));
        JavascriptExecutor js = (JavascriptExecutor) driver;
        String primaryCommentTextAreaXPath = "//div[@role='textbox' and @contenteditable='true' and (contains(@class, 'notranslate') or contains(@class, 'x1t2pt76') or contains(@class, 'x1n2onr6'))]";
        String fallbackCommentTextAreaXPath = ".//div[contains(@class, 'x1n2onr6') or contains(@class, 'x1ja2u2z')]//div[@contenteditable='true' and (contains(@aria-label, 'Comment') or contains(@class, 'notranslate'))]";
        String commentButtonXPath = ".//div[contains(@class, 'x1i10hfl') and (.//span[contains(translate(text(), 'COMMENT', 'comment'), 'comment')] or contains(@aria-label, 'Comment') or contains(@aria-label, 'Leave a comment')) and not(contains(@class, 'x1yztbdb'))]";

        try {
            // Handle alerts before interaction
            try {
                driver.switchTo().alert().dismiss();
                System.out.println("[DEBUG] Dismissed alert before commenting");
            } catch (NoAlertPresentException e) {
                System.out.println("[DEBUG] No alert present before commenting");
            }

            // Remove overlays
            js.executeScript(
                    "let overlays = document.querySelectorAll('div[role=\"dialog\"], div[class*=\"popup\"], div[class*=\"cookie\"], div[class*=\"modal\"], div[class*=\"tooltip\"]');" +
                            "overlays.forEach(el => el.style.display = 'none');"
            );

            // Click comment button without selecting post
            WebElement commentButton = wait.until(ExpectedConditions.elementToBeClickable(post.findElement(By.xpath(commentButtonXPath))));
            js.executeScript("arguments[0].scrollIntoView({block: 'center'});", commentButton);
            try {
                js.executeScript("arguments[0].click();", commentButton);
            } catch (ElementClickInterceptedException e) {
                System.out.println("[DEBUG] Comment button intercepted, retrying JavaScript click");
                js.executeScript("arguments[0].click();", commentButton);
            }
            System.out.println("[DEBUG] Clicked comment button");
            Thread.sleep(800);

            // Find comment text area
            WebElement textArea = null;
            try {
                textArea = wait.until(ExpectedConditions.elementToBeClickable(By.xpath(primaryCommentTextAreaXPath)));
                System.out.println("[DEBUG] Comment text area found with primary XPath");
            } catch (TimeoutException e) {
                try {
                    textArea = wait.until(ExpectedConditions.elementToBeClickable(post.findElement(By.xpath(fallbackCommentTextAreaXPath))));
                    System.out.println("[DEBUG] Comment text area found with fallback XPath");
                } catch (TimeoutException e2) {
                    String commentSectionHtml = post.findElement(By.xpath(".//div[contains(@class, 'x1n2onr6') or contains(@class, 'comment') or contains(@class, 'x1ja2u2z')]")).getAttribute("outerHTML");
                    System.out.println("[DEBUG] Comment text area not found. Comment section HTML (truncated): " +
                            (commentSectionHtml.length() > 500 ? commentSectionHtml.substring(0, 500) + "..." : commentSectionHtml));
                    throw new TimeoutException("Failed to locate comment text area: " + e2.getMessage());
                }
            }

            // Normalize comment for input
            String normalizedComment = comment.replaceAll("[\\r\\n]+", "\n").trim();
            String[] paragraphs = normalizedComment.split("\n");
            String formattedComment = String.join("\n", paragraphs);

            // Set text with JavaScript
            int maxAttempts = 2;
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                try {
                    js.executeScript(
                            "const editor = arguments[0];" +
                                    "editor.focus();" +
                                    "editor.innerText = arguments[1];" +
                                    "const inputEvent = new InputEvent('input', {bubbles: true});" +
                                    "const changeEvent = new Event('change', {bubbles: true});" +
                                    "editor.dispatchEvent(inputEvent);" +
                                    "editor.dispatchEvent(changeEvent);",
                            textArea, formattedComment
                    );
                    System.out.println("[DEBUG] Set comment text (attempt " + attempt + ")");
                    Thread.sleep(800);

                    // Verify content
                    String expectedContent = formattedComment.replaceAll("\\s+", " ").trim();
                    String actualContent = (String) js.executeScript(
                            "return arguments[0].innerText.replace(/\\s+/g, ' ').trim();",
                            textArea
                    );

                    if (actualContent.equals(expectedContent)) {
                        System.out.println("[DEBUG] Content verified successfully");
                        break;
                    } else {
                        System.out.println("[DEBUG] Content mismatch (attempt " + attempt + "). Expected: " +
                                expectedContent.substring(0, Math.min(100, expectedContent.length())) + "...");
                        System.out.println("[DEBUG] Actual: " +
                                actualContent.substring(0, Math.min(100, actualContent.length())) + "...");
                        if (attempt == maxAttempts) {
                            // Fallback to sendKeys
                            System.out.println("[DEBUG] Falling back to sendKeys");
                            textArea.clear();
                            textArea.sendKeys(formattedComment);
                            Thread.sleep(800);
                            actualContent = (String) js.executeScript(
                                    "return arguments[0].innerText.replace(/\\s+/g, ' ').trim();",
                                    textArea
                            );
                            if (!actualContent.equals(expectedContent)) {
                                String textAreaHtml = (String) js.executeScript("return arguments[0].innerHTML;", textArea);
                                System.out.println("[DEBUG] Text area HTML: " +
                                        (textAreaHtml.length() > 500 ? textAreaHtml.substring(0, 500) + "..." : textAreaHtml));
                                throw new RuntimeException("Failed to set comment text after sendKeys fallback");
                            }
                        }
                    }
                } catch (Exception e) {
                    System.out.println("[DEBUG] Failed to set comment text (attempt " + attempt + "): " + e.getMessage());
                    if (attempt == maxAttempts) {
                        throw new RuntimeException("Failed to set comment text after " + maxAttempts + " attempts: " + e.getMessage());
                    }
                    Thread.sleep(800);
                }
            }

            // Handle alerts before submission
            try {
                driver.switchTo().alert().dismiss();
                System.out.println("[DEBUG] Dismissed alert before submitting comment");
            } catch (NoAlertPresentException e) {
                System.out.println("[DEBUG] No alert present before submitting comment");
            }

            // Submit comment
            js.executeScript(
                    "arguments[0].dispatchEvent(new KeyboardEvent('keydown', {key: 'Enter', bubbles: true, composed: true}));",
                    textArea
            );
            System.out.println("[DEBUG] Submitted comment");
            Thread.sleep(1500);

            // Verify comment
            String verifyText = comment.substring(0, Math.min(20, comment.length())).replace("\"", "\\\"");
            boolean commentPosted = !driver.findElements(By.xpath(
                    ".//div[contains(@class, 'x1yztbdb') and contains(., '" + verifyText + "')]")).isEmpty();
            if (commentPosted) {
                System.out.println("[INFO] Comment posted and verified");
            } else {
                System.out.println("[WARNING] Comment may not have been posted");
            }
        } catch (Exception e) {
            throw new Exception("Failed to post comment: " + e.getMessage());
        }
    }
    private static void clickLikeButton(WebDriver driver, WebElement post) throws Exception {
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        JavascriptExecutor js = (JavascriptExecutor) driver;
        String likeButtonXPath = ".//div[contains(@class, 'x1i10hfl') and (.//span[contains(text(), 'Like')] or @aria-label='Like')]";

        try {
            // Handle alerts
            try {
                driver.switchTo().alert().dismiss();
                System.out.println("[DEBUG] Dismissed alert before liking");
            } catch (NoAlertPresentException e) {
                // No alert, continue
            }

            WebElement likeButton = wait.until(ExpectedConditions.elementToBeClickable(post.findElement(By.xpath(likeButtonXPath))));
            js.executeScript("arguments[0].scrollIntoView({block: 'center'});", likeButton);
            Thread.sleep(500);
            js.executeScript(
                    "let overlays = document.querySelectorAll('div[role=\"dialog\"], div[class*=\"popup\"], div[class*=\"tooltip\"]');" +
                            "overlays.forEach(el => el.style.display = 'none');"
            );
            try {
                likeButton.click();
                System.out.println("[INFO] Liked post successfully");
            } catch (ElementClickInterceptedException e) {
                System.out.println("[DEBUG] Like button intercepted, trying JavaScript click");
                js.executeScript("arguments[0].click();", likeButton);
                System.out.println("[INFO] Liked post via JavaScript");
            }
        } catch (Exception e) {
            throw new Exception("Failed to like post: " + e.getMessage());
        }
    }
    private static String extractPostId(WebElement post) {
        try {
            String id = post.getAttribute("id");
            if (id != null && id.startsWith("hyperfeed_story_")) {
                return id;
            }

            String dataFt = post.getAttribute("data-ft");
            if (dataFt != null && dataFt.contains("\"top_level_post_id\"")) {
                return new JSONObject(dataFt).getString("top_level_post_id");
            }

            List<WebElement> links = post.findElements(By.xpath(".//a[contains(@href,'/posts/')]"));
            if (!links.isEmpty()) {
                String href = links.get(0).getAttribute("href");
                Pattern p = Pattern.compile("/posts/(\\d+)");
                Matcher m = p.matcher(href);
                if (m.find()) return m.group(1);
            }

            return "hash_" + Math.abs(post.getLocation().hashCode());
        } catch (Exception e) {
            return "hash_" + Math.abs(post.getLocation().hashCode());
        }
    }

    private static LocalDateTime getPostTime(WebElement post) {
        try {
            WebElement timeElement = post.findElement(By.xpath(".//abbr | .//a[contains(@href,'/posts/')]"));
            String timeText = timeElement.getAttribute("title") != null
                    ? timeElement.getAttribute("title")
                    : timeElement.getText();
            return parseFacebookTime(timeText);
        } catch (Exception e) {
            return LocalDateTime.now();
        }
    }

    private static LocalDateTime parseFacebookTime(String fbTime) {
        fbTime = fbTime.replace("·", "").trim();
        if (fbTime.contains("mins ago")) {
            int mins = Integer.parseInt(fbTime.replaceAll("\\D+", ""));
            return LocalDateTime.now().minusMinutes(mins);
        } else if (fbTime.contains("hrs ago")) {
            int hours = Integer.parseInt(fbTime.replaceAll("\\D+", ""));
            return LocalDateTime.now().minusHours(hours);
        } else if (fbTime.contains("Yesterday")) {
            return LocalDateTime.now().minusDays(1);
        } else {
            try {
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MMMM d, yyyy 'at' h:mm a");
                return LocalDateTime.parse(fbTime, formatter);
            } catch (Exception e) {
                return LocalDateTime.now();
            }
        }
    }

    private static String cleanPostText(WebElement post) {
        try {
            List<WebElement> contentElements = post.findElements(By.xpath(
                    ".//div[@data-ad-preview='message'] | " +
                            ".//div[contains(@class,'x1iorvi4')] | " + // Modern FB class
                            ".//div[contains(@class,'x1yztbdb')] | " + // Modern FB class
                            ".//div[contains(@class,'userContent')]"));

            return contentElements.stream()
                    .map(WebElement::getText)
                    .collect(Collectors.joining("\n"))
                    .replaceAll("\\s+", " ")
                    .trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean containsKeyword(String text) {
        return Arrays.stream(KEYWORDS).anyMatch(k -> text.toLowerCase().contains(k.toLowerCase()));
    }

    private static String generateReply(String postText) throws IOException {
        String prompt = String.format(
                "Now I want to give a reply to this post on Facebook. But I want you to sketch out the reply to me. I want it to be very very friendly and encouraging. Let the first paragraph be directly addressing the question or issue raised in the post, Also you can add like a bit of my own experience(just draft it out yourself) Then how I've been managing it and how my doctor told me about how good an anti Inflammatory diet will help me in this my journey which it has really helped a lot. And he was also kind enough to tell me to go get a diet book in Amazon titled ,\"Anti-Inflammatory Blueprint Chronicle: An Immersive look into Healthy dietary habits for Good Health\"(book title should be in uppercase) by Jeremy Nowak. Proceed to refer the person to the book. Also make the answer fairly detailed and realistic and helpful.stress on the diet part so that the person can be convinced to get the book.Also talk about my own symptoms and how frustrating it was. Till my doctor was kind enough to introduce the AIP diet to me. And talk about how it has helped me a lot and subdued my symptoms.Also give them other tips too,and when giving another tips, talk about stress management and how it's really important. Stress on the need of proper practices help ease there symptoms.Also tell her the reasons she should be considering the diet . It should be very convincing pls.Pls answer in a fairy detailed here. Also encourage her and cheer her up.  \n" +
                        "Here is a sample response for you to model your replies after: [I'm so sorry to hear about your daughter's pneumonia and that you're now feeling ill too. That must be incredibly stressful, especially while managing ankylosing spondylitis. I went through something similar last year when my son had pneumonia and I was on immunosuppressants for my rheumatoid arthritis. It's scary when you're already dealing with chronic illness and then face potential infections!\n" +
                        "\n" +
                        "Yes, Rinvoq (upadacitinib) does increase your susceptibility to infections, including bacterial pneumonia. When I was taking biologics, my rheumatologist always emphasized that I needed to contact them right away if I developed fever, sore throat, or other infection symptoms. Those symptoms you're describing - severe sore throat, muscle aches, spine inflammation, fever, and headache - definitely warrant medical attention, especially given your exposure to bacterial pneumonia.\n" +
                        "\n" +
                        "Important steps to take right now:\n" +
                        "\n" +
                        "1. Call your rheumatologist's after-hours line immediately - they need to know you've been exposed to bacterial pneumonia and are symptomatic\n" +
                        "2. If you can't reach them, consider urgent care or emergency services - don't wait until it progresses further\n" +
                        "3. Be sure to mention that you're on Rinvoq when seeking medical care\n" +
                        "4. Stay hydrated and rest as much as possible in the meantime\n" +
                        "5. Monitor your temperature - write down readings to share with your doctor\n" +
                        "\n" +
                        "While waiting for medical attention, I found that an anti-inflammatory approach helped support my immune system during illness. My doctor recommended \"ANTI-INFLAMMATORY BLUEPRINT CHRONICLE: AN IMMERSIVE LOOK INTO HEALTHY DIETARY HABITS FOR GOOD HEALTH\" by Jeremy Nowak (available on Amazon), which guided me through foods that help reduce inflammation during illness and recovery.\n" +
                        "\n" +
                        "The combination of medical care and inflammation management through diet really helped me recover faster. Remember though, dietary changes complement medical treatment but don't replace it - especially when immunocompromised!\n" +
                        "\n" +
                        "From my experience with immunosuppressants, doctors take infection risks very seriously and may temporarily adjust your medication. Don't feel like you're overreacting by seeking immediate help - protecting your health is crucial, especially with ankylosing spondylitis that can flare with infections.\n" +
                        "\n" +
                        "Sending strength your way during this challenging time! You're doing the right thing by seeking advice, and I hope both]", postText);

        return askAI(prompt);
    }

    private static Set<String> loadProcessedPosts() {
        try {
            if (Files.exists(PROCESSED_POSTS_FILE)) {
                return new HashSet<>(Files.readAllLines(PROCESSED_POSTS_FILE));
            }
        } catch (IOException e) {
            logError("Failed to load processed posts: " + e.getMessage());
        }
        return new HashSet<>();
    }

    private static void saveProcessedPosts() {
        try {
            Files.write(PROCESSED_POSTS_FILE, processedPosts, StandardOpenOption.CREATE);
        } catch (IOException e) {
            logError("Failed to save processed posts: " + e.getMessage());
        }
    }

    private static void recordInteraction(String postId, String postText, String reply) {
        processedPosts.add(postId);
        totalInteractionsToday++;

        String logEntry = String.format("[%s] %s -> %s\n",
                LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                postText.substring(0, Math.min(50, postText.length())),
                reply.substring(0, Math.min(50, reply.length())));

        try {
            Files.write(LOG_FILE, logEntry.getBytes(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("Failed to log interaction: " + e.getMessage());
        }
    }

    private static void loginToFacebook(WebDriver driver, String email, String password) {
        System.out.println("[DEBUG] Attempting login...");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(20));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        try {
            driver.get("https://www.facebook.com");
            System.out.println("[DEBUG] Navigated to: " + driver.getCurrentUrl());

            // Handle any initial alerts
            try {
                driver.switchTo().alert().dismiss();
                System.out.println("[DEBUG] Dismissed initial login alert");
            } catch (NoAlertPresentException e) {
                System.out.println("[DEBUG] No initial login alert present");
            }

            // Check if already logged in
            if (isLoggedIn(driver, wait)) {
                System.out.println("[INFO] Already logged in");
                return;
            }

            int maxLoginAttempts = 3;
            for (int attempt = 1; attempt <= maxLoginAttempts; attempt++) {
                System.out.println("\n=== MAIN LOGIN PAGE DETECTED (Attempt " + attempt + "/" + maxLoginAttempts + ") ===");
                try {
                    // Email field
                    WebElement emailField = wait.until(ExpectedConditions.elementToBeClickable(
                            By.xpath("//input[@id='email' or @name='email' or @data-testid='royal-email' or contains(@placeholder, 'Email')]")
                    ));
                    emailField.clear();
                    emailField.sendKeys(email);
                    System.out.println("[DEBUG] Entered email");

                    // Password field
                    WebElement passwordField = wait.until(ExpectedConditions.elementToBeClickable(
                            By.xpath("//input[@id='pass' or @name='pass' or @data-testid='royal-pass' or contains(@placeholder, 'Password')]")
                    ));
                    passwordField.clear();
                    passwordField.sendKeys(password);
                    System.out.println("[DEBUG] Entered password");

                    // Remove overlays
                    js.executeScript(
                            "let overlays = document.querySelectorAll('div[role=\"dialog\"], div[class*=\"popup\"], div[class*=\"cookie\"], div[class*=\"modal\"]');" +
                                    "overlays.forEach(el => el.style.display = 'none');"
                    );

                    // Login button
                    WebElement loginButton = wait.until(ExpectedConditions.elementToBeClickable(
                            By.xpath("//button[@name='login' or @type='submit' or @data-testid='royal_login_button' or contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'log in')]")
                    ));
                    try {
                        loginButton.click();
                        System.out.println("[DEBUG] Clicked login button");
                    } catch (ElementClickInterceptedException e) {
                        System.out.println("[DEBUG] Login button intercepted, trying JavaScript click");
                        js.executeScript("arguments[0].click();", loginButton);
                    }
                    System.out.println("[DEBUG] Submitted login form");
                    Thread.sleep(3000);

                    // Handle post-login alerts
                    try {
                        driver.switchTo().alert().dismiss();
                        System.out.println("[DEBUG] Dismissed post-login alert");
                    } catch (NoAlertPresentException e) {
                        // No alert, continue
                    }

                    if (isLoggedIn(driver, wait)) {
                        System.out.println("[INFO] Login successful!");
                        return;
                    } else {
                        System.out.println("[DEBUG] Login attempt " + attempt + " failed, retrying...");
                        Thread.sleep(2000);
                    }
                } catch (Exception e) {
                    System.err.println("[DEBUG] Login attempt " + attempt + " failed: " + e.getMessage());
                    if (attempt == maxLoginAttempts) {
                        throw new RuntimeException("Failed to login after " + maxLoginAttempts + " attempts: " + e.getMessage());
                    }
                    Thread.sleep(2000);
                }
            }
        } catch (Exception e) {
            System.err.println("[ERROR] Login error: " + e.getMessage());
            throw new RuntimeException("Login failed: " + e.getMessage());
        }
    }

    private static boolean isLoggedIn(WebDriver driver, WebDriverWait wait) {
        try {
            wait.until(ExpectedConditions.presenceOfElementLocated(
                    By.xpath("//*[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), \"what's on your mind\") or contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'create post') or contains(@placeholder, 'post') or contains(@value, 'post')]")
            ));
            System.out.println("[DEBUG] isLoggedIn: hasCreatePost=true");
            return true;
        } catch (TimeoutException e) {
            System.out.println("[DEBUG] isLoggedIn failed: " + e.getMessage());
            return false;
        }
    }
    private static boolean isActiveCaptchaPresent(WebDriver driver) {
        try {
            List<WebElement> captchas = driver.findElements(By.xpath(
                    "//*[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'captcha') or " +
                            "contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'security check') or " +
                            "contains(@src, 'captcha')][not(contains(@style, 'display:none'))]"
            ));
            return !captchas.isEmpty() && captchas.get(0).isDisplayed();
        } catch (Exception e) {
            return false;
        }
    }


    private static List<String> fetchGroupUrls(WebDriver driver) {
        Set<String> groupUrls = new HashSet<>();
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        System.out.println("[DEBUG] Fetching group URLs...");
        try {
            driver.get("https://www.facebook.com/groups/feed?_=" + System.currentTimeMillis());
            Thread.sleep(3000);

            // Handle any initial alerts
            try {
                driver.switchTo().alert().dismiss();
                System.out.println("[DEBUG] Dismissed initial alert");
            } catch (NoAlertPresentException e) {
                System.out.println("[DEBUG] No initial alert present");
            }

            if (!isGroupsPageLoaded(driver)) {
                System.err.println("[ERROR] Groups page failed to load");
                return new ArrayList<>();
            }

            System.out.println("[DEBUG] Looking for 'See All' button...");
            try {
                WebElement seeAllButton = wait.until(ExpectedConditions.elementToBeClickable(
                        By.xpath("//span[contains(translate(text(), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz'), 'see all') or contains(@aria-label, 'See all') or contains(text(), 'View all')]")
                ));
                js.executeScript("arguments[0].scrollIntoView({block: 'center'});", seeAllButton);
                Thread.sleep(500);
                js.executeScript(
                        "let overlays = document.querySelectorAll('div[role=\"dialog\"], div[class*=\"popup\"], div[class*=\"cookie\"], div[class*=\"modal\"]');" +
                                "overlays.forEach(el => el.style.display = 'none');"
                );
                try {
                    seeAllButton.click();
                    System.out.println("[DEBUG] Clicked 'See All' button");
                } catch (ElementNotInteractableException e) {
                    System.out.println("[DEBUG] 'See All' button not interactable, trying JavaScript click");
                    js.executeScript("arguments[0].click();", seeAllButton);
                }
                Thread.sleep(3000);
            } catch (TimeoutException | NoSuchElementException e) {
                System.out.println("[DEBUG] 'See All' button not found: " + e.getMessage());
            }

            System.out.println("[DEBUG] Scrolling to load groups...");
            int maxScrollAttempts = 10;
            int previousGroupCount = 0;
            int noNewGroupsCount = 0;

            for (int attempt = 1; attempt <= maxScrollAttempts; attempt++) {
                // Handle alerts during scrolling
                try {
                    driver.switchTo().alert().dismiss();
                    System.out.println("[DEBUG] Dismissed alert during scroll attempt " + attempt);
                } catch (NoAlertPresentException e) {
                    // No alert, continue
                }

                List<WebElement> groupLinks = wait.until(ExpectedConditions.presenceOfAllElementsLocatedBy(
                        By.xpath("//a[contains(@href, '/groups/') and contains(@role, 'link') and " +
                                "not(contains(@href, 'groups/joined')) and " +
                                "not(contains(@href, 'groups/members')) and " +
                                "not(contains(@href, 'groups/discover'))]")
                ));
                System.out.println("[DEBUG] Found " + groupLinks.size() + " potential group links in attempt " + attempt);

                int newValidUrls = 0;
                for (WebElement link : groupLinks) {
                    try {
                        String href = link.getAttribute("href");
                        if (href != null) {
                            System.out.println("[DEBUG] Raw href: " + href);
                            String cleanUrl = href.split("\\?")[0].replaceAll("/$", "");
                            System.out.println("[DEBUG] Cleaned URL: " + cleanUrl);
                            if (isActualGroupUrl(cleanUrl) && groupUrls.add(cleanUrl)) {
                                System.out.println("[DEBUG] Added group: " + cleanUrl);
                                newValidUrls++;
                            } else {
                                System.out.println("[DEBUG] URL rejected by validation: " + cleanUrl);
                            }
                        }
                    } catch (StaleElementReferenceException e) {
                        System.out.println("[DEBUG] Stale element skipped during href extraction");
                        continue;
                    }
                }

                System.out.println("[DEBUG] Added " + newValidUrls + " new valid groups in this iteration. Total: " + groupUrls.size());

                if (groupUrls.size() == previousGroupCount) {
                    noNewGroupsCount++;
                } else {
                    noNewGroupsCount = 0;
                }
                previousGroupCount = groupUrls.size();

                if (groupUrls.size() >= 70 || noNewGroupsCount >= 3) {
                    break;
                }

                js.executeScript("window.scrollBy(0, document.body.scrollHeight);");
                Thread.sleep(3000);
            }

            System.out.println("[DEBUG] Found " + groupUrls.size() + " groups: " + groupUrls);
            return new ArrayList<>(groupUrls);

        } catch (Exception e) {
            System.err.println("[ERROR] Error fetching groups: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    private static boolean isGroupsPageLoaded(WebDriver driver) {
        try {
            boolean hasGroupsHeader = driver.findElements(
                    By.xpath("//h1[contains(text(), 'Groups') or contains(text(), 'Your groups')]")).size() > 0;
            boolean hasGroupsContent = driver.findElements(
                    By.xpath("//a[contains(@href, '/groups/')]")).size() > 0;
            boolean hasGroupsSection = !driver.findElements(
                    By.xpath("//div[contains(@aria-label, 'Groups') or contains(@data-testid, 'groups')]")).isEmpty();
            return hasGroupsHeader || hasGroupsContent || hasGroupsSection;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isActualGroupUrl(String url) {
        // Only accept URLs like https://(www|web).facebook.com/groups/[numeric_id]/
        return url.matches("https://(www|web)\\.facebook\\.com/groups/\\d+/?$");
    }

    private static boolean isGroupPage(WebDriver driver) {
        try {
            String currentUrl = driver.getCurrentUrl();
            if (!currentUrl.contains("/groups/") ||
                    currentUrl.contains("/groups/joined") ||
                    currentUrl.contains("/groups/members")) {
                return false;
            }
            boolean hasGroupName = !driver.findElements(
                    By.xpath("//h1[contains(@class, 'group-name') or contains(@id, 'group-name')]")).isEmpty();
            boolean hasGroupHeader = !driver.findElements(
                    By.xpath("//div[contains(@aria-label, 'Group') and contains(@role, 'banner')]")).isEmpty();
            boolean hasPosts = !driver.findElements(
                    By.xpath("//div[@role='article']")).isEmpty();
            return hasGroupName || hasGroupHeader || hasPosts;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * @deprecated. Retained for reference.
     */
    private static WebElement refreshElement(WebDriver driver, By locator, int attempts) {
        for (int i = 0; i < attempts; i++) {
            try {
                return driver.findElement(locator);
            } catch (StaleElementReferenceException e) {
                System.out.println("Element stale, retrying...");
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                }
            }
        }
        throw new NoSuchElementException("Failed to refresh stale element after " + attempts + " attempts");
    }

    private static String askAI(String prompt) throws IOException {
        OkHttpClient client = new OkHttpClient();
        String[] openAIModels = {"gpt-4-turbo", "gpt-3.5-turbo"};
        String responseContent = null;
        int maxRetries = 3;

        for (String model : openAIModels) {
            for (int attempt = 1; attempt <= maxRetries; attempt++) {
                try {
                    System.out.println("[DEBUG] Attempting to use OpenAI model: " + model + " (Attempt " + attempt + ")");
                    JSONObject body = new JSONObject()
                            .put("model", model)
                            .put("messages", new JSONArray()
                                    .put(new JSONObject()
                                            .put("role", "user")
                                            .put("content", prompt)))
                            .put("temperature", 0.7)
                            .put("max_tokens", 300);

                    Request request = new Request.Builder()
                            .url("https://api.openai.com/v1/chat/completions")
                            .addHeader("Authorization", "Bearer " + OPENAI_API_KEY)
                            .addHeader("Content-Type", "application/json")
                            .post(RequestBody.create(body.toString(), MediaType.get("application/json")))
                            .build();

                    try (Response response = client.newCall(request).execute()) {
                        if (!response.isSuccessful()) {
                            String errorBody = response.body().string();
                            if (errorBody.contains("model_not_found") && !model.equals(openAIModels[openAIModels.length - 1])) {
                                break; // Try next model
                            }
                            throw new IOException("Unexpected OpenAI response code " + response + ": " + errorBody);
                        }

                        String responseBody = response.body().string();
                        JSONObject jsonResponse = new JSONObject(responseBody);

                        if (jsonResponse.has("choices") && jsonResponse.getJSONArray("choices").length() > 0) {
                            responseContent = jsonResponse.getJSONArray("choices")
                                    .getJSONObject(0)
                                    .getJSONObject("message")
                                    .getString("content");
                            System.out.println("[DEBUG] Successfully used OpenAI model: " + model);
                            return responseContent;
                        } else {
                            throw new IOException("Unexpected OpenAI API response: " + responseBody);
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[DEBUG] Failed with OpenAI model " + model + " (Attempt " + attempt + "): " + e.getMessage());
                    if (attempt < maxRetries) {
                        try {
                            Thread.sleep(2000 * attempt); // Exponential backoff
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }
            }
        }

        if (responseContent == null) {
            throw new IOException("Failed to get response from any AI model");
        }
        return responseContent;
    }

    private static void waitForPageLoad(WebDriver driver) {
        new WebDriverWait(driver, Duration.ofSeconds(30)).until(
                webDriver -> ((JavascriptExecutor) webDriver).executeScript("return document.readyState").equals("complete")
        );
    }

    private static void logError(String message) {
        try {
            Files.write(LOG_FILE, (message + "\n").getBytes(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("Failed to log error: " + message);
        }
    }

    /**
     * @deprecated. Retained for reference.
     */
    private static boolean isSessionValid(WebDriver driver) {
        try {
            driver.getCurrentUrl();
            return true;
        } catch (Exception e) {
            System.err.println("[DEBUG] Session invalid: " + e.getMessage());
            return false;
        }
    }

    private static WebDriver initializeWebDriver() {
        try {
            WebDriverManager.chromedriver()
                    .driverVersion("123.0.6312.122")
                    .browserVersion("123.0.6312.124")
                    .avoidBrowserDetection()
                    .avoidOutputTree()
                    .clearDriverCache()
                    .clearResolutionCache()
                    .setup();
        } catch (Exception e) {
            System.err.println("WebDriverManager setup failed: " + e.getMessage());
            System.err.println("Please manually download ChromeDriver 123.0.6312.122 from https://chromedriver.storage.googleapis.com/index.html?path=123.0.6312.122/");
            System.exit(1);
        }

        ChromeOptions options = new ChromeOptions();
        options.addArguments(
                "--disable-notifications",
                "--disable-blink-features=AutomationControlled",
                "--no-sandbox",
                "--disable-dev-shm-usage",
                "--remote-allow-origins=*"
        );
        options.setExperimentalOption("excludeSwitches", Collections.singletonList("enable-automation"));

        System.setProperty("webdriver.chrome.silentOutput", "true");
        java.util.logging.Logger.getLogger("org.openqa.selenium").setLevel(java.util.logging.Level.OFF);

        return new ChromeDriver(options);
    }

    private static void highlightPost(WebDriver driver, WebElement post) {
        ((JavascriptExecutor) driver).executeScript(
                "arguments[0].style.boxShadow='0 0 0 3px rgba(255,0,0,0.5)';", post);
        //takeScreenshot(driver, "post-highlight");
    }

    private static void validatePostStructure(WebElement post) {
        String outerHtml = post.getAttribute("outerHTML");
        if (outerHtml.contains("data-testid=\"comment\"") ||
                outerHtml.contains("role=\"comment\"")) {
            throw new IllegalStateException("Element is a comment, not a post");
        }
    }

    /**
     * Checks if the given element is part of a Facebook comment section
     *
     * @param element The WebElement to check
     * @return true if the element is within a comment section, false otherwise
     * /**
     *      * @deprecated. Retained for reference.
     *
     */
    private static boolean isComment(WebElement element) {
        try {
            // Check ancestor elements for comment indicators
            boolean hasCommentAncestor = element.findElements(By.xpath(
                    ".//ancestor::div[contains(@role, 'comment') or " +
                            "contains(@class, 'comment') or " +
                            "contains(@data-testid, 'comment') or " +
                            "contains(@aria-label, 'Comment')]"
            )).size() > 0;

            // Check the element itself for comment indicators
            boolean isCommentElement = element.getAttribute("role") != null &&
                    element.getAttribute("role").contains("comment") ||
                    element.getAttribute("class") != null &&
                            element.getAttribute("class").contains("comment") ||
                    element.getAttribute("data-testid") != null &&
                            element.getAttribute("data-testid").contains("comment");

            // Check if the element is a reply to a comment
            boolean isReply = element.findElements(By.xpath(
                    ".//ancestor::div[contains(@class, 'reply') or " +
                            "contains(@class, 'x1n2onr6') or " +
                            "contains(@class, 'x1ypdohk')]"
            )).size() > 0;

            return hasCommentAncestor || isCommentElement || isReply;

        } catch (StaleElementReferenceException e) {
            System.err.println("[DEBUG] Element went stale during comment check");
            return false;
        } catch (Exception e) {
            System.err.println("[DEBUG] Error checking if element is comment: " + e.getMessage());
            return false;
        }
    }

    /**
     * @deprecated. Retained for reference.
     */
    private static boolean postCommentToPost(WebDriver driver, WebElement postContainer, String commentText) {
        try {
            // Click comment button with JavaScript to avoid interception
            WebElement commentBtn = postContainer.findElement(By.xpath(COMMENT_BUTTON_XPATH));
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", commentBtn);
            Thread.sleep(1500);

            // Find and focus comment box
            WebElement commentBox = new WebDriverWait(driver, Duration.ofSeconds(5))
                    .until(ExpectedConditions.elementToBeClickable(
                            postContainer.findElement(By.xpath(COMMENT_TEXTAREA_XPATH))));

            // Type comment with human-like delays
            commentBox.click();
            for (char c : commentText.toCharArray()) {
                commentBox.sendKeys(String.valueOf(c));
                Thread.sleep(50 + (int) (Math.random() * 100));
            }
            Thread.sleep(500);

            // Submit comment
            commentBox.sendKeys(Keys.ENTER);
            Thread.sleep(2000);

            return true;
        } catch (Exception e) {
            System.err.println("Comment failed: " + e.getMessage());
            //takeScreenshot(driver, "comment_fail_" + System.currentTimeMillis());
            return false;
        }
    }

    /**
     * @deprecated. Retained for reference.
     */
    private static WebElement findElementWithRetries(WebElement context, String primaryXpath, String[] fallbacks) {
        try {
            // Try primary XPath first
            try {
                return context.findElement(By.xpath(primaryXpath));
            } catch (NoSuchElementException e) {
                // Try fallbacks
                for (String fallback : fallbacks) {
                    try {
                        return context.findElement(By.xpath(fallback));
                    } catch (NoSuchElementException ex) {
                        continue;
                    }
                }
            }
            return null;
        } catch (StaleElementReferenceException e) {
            System.err.println("Element went stale during search");
            return null;
        }
    }
}