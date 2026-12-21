package local.storyreader;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class Vision {
    static final int HEIGHT = 854;

    record Point(int x, int y) {}

    static final class Frame {
        final int width;
        final int height;
        final int[] pixels;

        Frame(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
        }

        int at(int x, int y) {
            return pixels[y * width + x];
        }

        boolean contains(int x, int y, int w, int h) {
            return x >= 0 && y >= 0 && x + w <= width && y + h <= height;
        }

        int[] sample(int x, int y, int w, int h, int cols, int rows) {
            int[] grid = new int[cols * rows];
            for (int row = 0; row < rows; row++) {
                for (int col = 0; col < cols; col++) {
                    grid[row * cols + col] = at(x + (2 * col + 1) * w / (2 * cols),
                            y + (2 * row + 1) * h / (2 * rows)) & 0xffffff;
                }
            }
            return grid;
        }
    }

    static final class Mark {
        final int x, y, width, height, columns, rows;
        final int[] colors;

        Mark(int x, int y, int width, int height, int columns, int rows, int[] colors) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.columns = columns;
            this.rows = rows;
            this.colors = colors;
        }

        static Mark crop(Frame f, int x, int y, int w, int h) {
            int cols = Math.min(w, 28), rows = Math.min(h, 17);
            return new Mark(x, y, w, h, cols, rows, f.sample(x, y, w, h, cols, rows));
        }

        double distance(Frame f, int left, int top, double limit) {
            if (!f.contains(left, top, width, height)) return 1;
            int sum = 0;
            int budget = (int) (limit * 765 * colors.length);
            for (int row = 0; row < rows; row++) {
                int index = (top + (2 * row + 1) * height / (2 * rows)) * f.width + left;
                for (int col = 0; col < columns; col++) {
                    sum += difference(f.pixels[index + (2 * col + 1) * width / (2 * columns)],
                            colors[row * columns + col]);
                }
                if (sum > budget) return 1;
            }
            return sum / (765.0 * colors.length);
        }

        Point find(Frame f, int x0, int y0, int x1, int y1, double threshold) {
            double best = threshold;
            Point hit = null;
            for (int top = Math.max(0, y0); top <= Math.min(y1, f.height - height); top++) {
                for (int left = Math.max(0, x0); left <= Math.min(x1, f.width - width); left++) {
                    double distance = distance(f, left, top, best);
                    if (distance < best) {
                        best = distance;
                        hit = new Point(left + width / 2, top + height / 2);
                    }
                }
            }
            return hit;
        }

        boolean hasVisibleContrast(Frame f, Point hit) {
            int min = 255, max = 0;
            for (int color : colors) {
                int level = luminance(color);
                min = Math.min(min, level);
                max = Math.max(max, level);
            }
            int contrast = max - min;
            if (contrast < 32) return false;

            int low = min + contrast / 3, high = max - contrast / 3;
            int left = hit.x() - width / 2, top = hit.y() - height / 2;
            int darkSum = 0, lightSum = 0, darkCount = 0, lightCount = 0;
            for (int row = 0; row < rows; row++) {
                int y = top + (2 * row + 1) * height / (2 * rows);
                for (int col = 0; col < columns; col++) {
                    int expected = luminance(colors[row * columns + col]);
                    int x = left + (2 * col + 1) * width / (2 * columns);
                    if (expected <= low) {
                        darkSum += luminance(f.at(x, y));
                        darkCount++;
                    } else if (expected >= high) {
                        lightSum += luminance(f.at(x, y));
                        lightCount++;
                    }
                }
            }
            // A bright flash can match the background, but it has no strokes in the expected places.
            return lightSum / (double) lightCount - darkSum / (double) darkCount >= contrast * .5;
        }
    }

    static int red(int c) { return (c >> 16) & 255; }
    static int green(int c) { return (c >> 8) & 255; }
    static int blue(int c) { return c & 255; }
    static int luminance(int c) { return (red(c) + 2 * green(c) + blue(c)) / 4; }

    static int difference(int first, int second) {
        return Math.abs(red(first) - red(second)) + Math.abs(green(first) - green(second))
                + Math.abs(blue(first) - blue(second));
    }

    static double difference(int[] first, int[] second) {
        if (first.length != second.length) return 1;
        int sum = 0;
        for (int i = 0; i < first.length; i++) sum += difference(first[i], second[i]);
        return sum / (765.0 * first.length);
    }

    private static boolean white(int c) {
        return red(c) >= 212 && green(c) >= 212 && blue(c) >= 212;
    }

    enum Status { READ, UNREAD, SKIPPED, UNMARKED, UNCERTAIN }

    record Episode(Point tap, Status status, int[] title) {}
    record Event(Point tap, Status status, int[] cover) {}
    record Detail(Point back, List<Episode> episodes, int infoX, int[] scrollSignature) {}
    record Rail(Point confirm, Event selected, Event next) {}
    record StartDialog(Point continuous, boolean checked, Point noVoice) {}
    private record CardEdge(int y, double score) {}

    private final Mark rate, order, confirm, railInfo, tab, info, back;
    private final Mark skip, unread, gold, eventRed, selectedGold, selectedRed;
    private final Mark voiceTitle, continuous, noVoice, playerMenu, rewardTitle, rewardOk;

    Vision(Mark[] marks) {
        rate = marks[0];
        confirm = marks[1];
        railInfo = marks[2];
        tab = marks[3];
        info = marks[4];
        back = marks[5];
        skip = marks[6];
        unread = marks[7];
        gold = marks[8];
        eventRed = marks[9];
        selectedGold = marks[10];
        selectedRed = marks[11];
        voiceTitle = marks[12];
        continuous = marks[13];
        noVoice = marks[14];
        playerMenu = marks[15];
        order = marks[16];
        rewardTitle = marks[17];
        rewardOk = marks[18];
    }

    boolean isPlayer(Frame f) {
        // The white ellipsis button remains in place while the characters and dialogue change.
        Point menu = playerMenu.find(f, f.width - 87, 23, f.width - 40, 50, .057);
        if (menu == null || !f.contains(menu.x - 19, menu.y - 16, 39, 33)
                || !playerMenu.hasVisibleContrast(f, menu)) return false;
        // Check the white disk outside the dots too, so a dimmed menu behind a dialog is excluded.
        return bright(f.at(menu.x, menu.y - 16)) && bright(f.at(menu.x, menu.y + 16))
                && bright(f.at(menu.x - 19, menu.y - 9)) && bright(f.at(menu.x + 19, menu.y - 9));
    }

    private static boolean bright(int c) {
        return red(c) >= 232 && green(c) >= 232 && blue(c) >= 232;
    }

    Point rewardButton(Frame f) {
        int center = f.width / 2;
        if (!white(f.at(center + 135, f.height / 2)) || !white(f.at(center + 195, f.height / 2))) return null;
        Point heading = rewardTitle.find(f, center - 119, 66, center - 54, 476, .073);
        if (heading == null || !rewardTitle.hasVisibleContrast(f, heading)
                || !white(f.at(heading.x - 100, heading.y))
                || !white(f.at(heading.x + 100, heading.y))) return null;
        Point ok = rewardOk.find(f, center - 41, heading.y + 86, center - 1, f.height - 35, .074);
        if (ok == null || !rewardOk.hasVisibleContrast(f, ok)
                || !bright(f.at(ok.x - 46, ok.y - 7))
                || !bright(f.at(ok.x + 46, ok.y - 7))) return null;
        return ok;
    }

    StartDialog startDialog(Frame f) {
        int center = f.width / 2;
        Point title = voiceTitle.find(f, center - 177, 222, center - 116, 258, .095);
        if (title == null) return null;
        Point label = continuous.find(f, center - 136, 523, center - 87, 547, .094);
        Point button = noVoice.find(f, center - 60, 590, center - 15, 620, .091);
        if (label == null || button == null) return null;

        int x = label.x - 128, y = label.y + 1;
        if (!f.contains(x - 15, y - 15, 31, 31)) return null;
        int pale = 0, pink = 0;
        for (int dy = -14; dy <= 14; dy++) {
            for (int dx = -14; dx <= 14; dx++) {
                int c = f.at(x + dx, y + dy);
                if (white(c)) pale++;
                if (red(c) > 188 && red(c) - green(c) > 49 && blue(c) > green(c) + 11) pink++;
            }
        }
        if (pale < 425 || (pink > 13 && pink < 60)) return null;
        return new StartDialog(new Point(x, y), pink >= 60, button);
    }

    Detail detail(Frame f) {
        Point activity = tab.find(f, f.width / 2 - 40, 84, f.width - 180, 111, .071);
        if (activity == null) return null;
        Point backButton = back.find(f, 12, 20, 77, 48, .105);
        if (backButton == null) return null;

        List<Episode> episodes = new ArrayList<>();
        int infoX = -1;
        int from = f.width - 116, to = f.width - 37;
        for (int y = 200; y <= 784; y++) {
            Point icon = info.find(f, from, y - info.height / 2, to, y - info.height / 2, .09);
            if (icon == null) continue;
            icon = info.find(f, icon.x - info.width / 2 - 4, y - info.height / 2 - 4,
                    icon.x - info.width / 2 + 4, y - info.height / 2 + 9, .09);
            int textX = icon.x - 527, textY = icon.y - 26;
            if (!f.contains(textX, textY, 274, 55)) continue;
            int whitePixels = 0, darkPixels = 0;
            for (int iy = textY; iy < textY + 44; iy += 3) {
                for (int ix = textX; ix < textX + 274; ix += 3) {
                    int c = f.at(ix, iy);
                    if (white(c)) whitePixels++;
                    if (green(c) < 135) darkPixels++;
                }
            }
            if (whitePixels < 1030 || darkPixels < 24) continue;
            infoX = icon.x;
            Status status = episodeStatus(f, icon);
            episodes.add(new Episode(new Point(textX + 130, icon.y), status,
                    f.sample(textX - 4, textY - 3, 225, 53, 45, 18)));
            y += 43;
        }
        if (episodes.isEmpty()) return null;
        int[] signature = f.sample(infoX - 530, 174, 515, 610, 37, 37);
        return new Detail(backButton, episodes, infoX, signature);
    }

    private Status episodeStatus(Frame f, Point icon) {
        int x = icon.x, y = icon.y;
        Point skipHit = skip.find(f, x - 114, y - 62, x - 83, y - 42, .105);
        Point redHit = unread.find(f, x - 57, y - 58, x - 44, y - 39, .12);
        if (skipHit != null && redHit != null) return Status.UNCERTAIN;
        if (skipHit != null) return Status.SKIPPED;
        if (redHit != null) return Status.UNREAD;
        return Status.READ;
    }

    Rail rail(Frame f) {
        Point button = confirm.find(f, f.width - 250, 776, f.width - 61, 805, .085);
        if (button == null) return null;
        Point railHit = railInfo.find(f, 83, 23, 173, 44, .075);
        if (railHit == null) return null;
        if (rate.find(f, 290, 11, f.width - 360, 25, .16) == null
                && order.find(f, f.width - 255, 24, f.width - 148, 41, .095) == null) return null;

        int left = railHit.x + 2;
        CardEdge selectedEdge = cardEdges(f, left + 6, 322, 137, 462, 528, false).stream()
                .max(Comparator.comparingDouble(CardEdge::score)).orElse(null);
        if (selectedEdge == null) {
            selectedEdge = cardEdges(f, left + 6, 322, 137, 325, 391, true).stream()
                    .max(Comparator.comparingDouble(CardEdge::score)).orElse(null);
        }
        if (selectedEdge == null) return new Rail(button, null, null);
        int bottom = selectedEdge.y();
        Event selected = event(f, left + 6, bottom, 322, 137, true);
        Event next = cardEdges(f, left, 227, 97, bottom + 96, bottom + 186, false).stream()
                .findFirst().map(edge -> event(f, left, edge.y(), 227, 97, false)).orElse(null);
        return new Rail(button, selected, next);
    }

    private static List<CardEdge> cardEdges(Frame f, int left, int width, int height,
            int start, int end, boolean topEdge) {
        List<CardEdge> hits = new ArrayList<>();
        double best = 0;
        int bestY = -1;
        for (int y = start; y <= end; y++) {
            int light = 0, contrast = 0, leftBorder = 0, rightBorder = 0;
            for (int x = left + 15; x < left + width - 15; x += 3) {
                // Rescaling the screenshot can blend the thin bottom line into the cover.
                int color = f.at(x, y);
                if (red(color) >= 202 && green(color) >= 202 && blue(color) >= 202) light++;
                if (!white(f.at(x, y - 4)) || !white(f.at(x, y + 4))) contrast++;
            }
            int top = topEdge ? y : y - height;
            for (int yy = top + 14; yy < top + height - 10; yy += 4) {
                if (whiteEdge(f, left - 2, left + 4, yy)) leftBorder++;
                if (whiteEdge(f, left + width - 5, left + width + 1, yy)) rightBorder++;
            }
            int horizontal = (width - 30 + 2) / 3, vertical = (height - 24 + 3) / 4;
            double score = light / (double) horizontal + .3 * contrast / horizontal
                    + .15 * (leftBorder + rightBorder) / vertical;
            if (light >= horizontal * .85 && contrast >= horizontal * .58
                    && leftBorder >= vertical * .60 && rightBorder >= vertical * .60 && score > best) {
                best = score;
                bestY = y;
            }
            if (bestY >= 0 && (y - bestY >= 7 || y == end)) {
                // The bright top line sits below the nominal top of the rounded card.
                hits.add(new CardEdge(topEdge ? bestY + height - 6 : bestY, best));
                best = 0;
                bestY = -1;
            }
        }
        return hits;
    }

    private static boolean whiteEdge(Frame f, int start, int end, int y) {
        for (int x = start; x <= end; x++) {
            if (white(f.at(x, y))) return true;
        }
        return false;
    }

    private Event event(Frame f, int left, int bottom, int width, int height, boolean large) {
        int right = left + width, top = bottom - height;
        Mark yellowMark = large ? selectedGold : gold, redMark = large ? selectedRed : eventRed;
        Point yellow = yellowMark.find(f, right - 28, top - 9, right - 6, top + 13, .115);
        Point red = redMark.find(f, right - 19, top - 10, right + 2, top + 9, .105);
        Status status = yellow != null ? Status.READ : red != null ? Status.UNREAD : Status.UNMARKED;
        if (yellow != null && red != null) status = Status.UNCERTAIN;
        return new Event(new Point(left + width / 2, bottom - height / 2), status,
                f.sample(left + width / 7, top + height / 4, width * 5 / 7, height * 2 / 3,
                        20, 12));
    }
}



