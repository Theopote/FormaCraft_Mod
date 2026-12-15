package com.formacraft.client.ui.panel.chat;

import com.formacraft.client.ui.panel.ChatPanel;

import net.minecraft.text.Text;
import net.minecraft.util.math.Direction;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record ChatPreviewAdjustCommand(int dx, int dy, int dz, String hint) {
            private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d{1,3})");
            private static final int MAX_ADJUST_COMMAND_LENGTH = 24;
            private static final Pattern NON_ADJUST_INTENT = Pattern.compile(
                    "房子|建筑|楼|层|墙|门|窗|屋顶|塔|院|桥|花园|风格|材质|颜色|改|换|建|造|删|拆|加|添|扩|"
                            + "(?<![a-z])(house|building|tower|floor|story|wall|door|window|roof|garden|bridge|style|material|"
                            + "build|create|make|add|change|replace|remove|delete|extend|generate)(?![a-z])"
            );

        public static ChatPreviewAdjustCommand parse(String raw, Direction facing) {
                if (raw == null) {
                    return null;
                }
                String text = raw.trim();
                if (text.isEmpty() || text.startsWith("/") || text.length() > MAX_ADJUST_COMMAND_LENGTH) {
                    return null;
                }
                String lower = text.toLowerCase(Locale.ROOT);
                // D5-02: Never hijack normal build/edit requests that happen to contain a direction word.
                if (NON_ADJUST_INTENT.matcher(lower).find()) {
                    return null;
                }

                int step = parseStep(lower);
                Direction dir = parseAbsoluteDirection(lower);
                if (dir == null) {
                    dir = parseRelativeDirection(lower, facing);
                }

                int dx = 0;
                int dy = 0;
                int dz = 0;

                if (dir != null) {
                    dx = dir.getOffsetX() * step;
                    dz = dir.getOffsetZ() * step;
                }
                if (containsAny(lower, "上移", "往上", "向上", "上挪", "抬高", "升高", "往高", "向高")
                        || containsWord(lower, "up", "raise")) {
                    dy = step;
                } else if (containsAny(lower, "下移", "往下", "向下", "下挪", "降低", "下降")
                        || containsWord(lower, "down", "lower")) {
                    dy = -step;
                }

                if (dx == 0 && dy == 0 && dz == 0) {
                    return null;
                }
                String hint = Text.translatable("formacraft.chat.preview.adjust.hint", dx, dy, dz).getString();
                return new ChatPreviewAdjustCommand(dx, dy, dz, hint);
            }

            public static int parseStep(String text) {
                Matcher m = NUMBER_PATTERN.matcher(text);
                if (m.find()) {
                    try {
                        int v = Integer.parseInt(m.group(1));
                        return Math.max(1, Math.min(32, v));
                    } catch (NumberFormatException e) {
                        ChatPanel.LOG.debug("parseStep number failed text={}", text);
                    }
                }
                if (text.contains("多一点") || text.contains("再多") || text.contains("再往")) {
                    return 2;
                }
                return 1;
            }

            public static Direction parseAbsoluteDirection(String text) {
                if (containsAny(text, "向北", "往北", "北移", "北挪") || containsWord(text, "north")) return Direction.NORTH;
                if (containsAny(text, "向南", "往南", "南移", "南挪") || containsWord(text, "south")) return Direction.SOUTH;
                if (containsAny(text, "向东", "往东", "东移", "东挪") || containsWord(text, "east")) return Direction.EAST;
                if (containsAny(text, "向西", "往西", "西移", "西挪") || containsWord(text, "west")) return Direction.WEST;
                return null;
            }

            public static Direction parseRelativeDirection(String text, Direction facing) {
                if (facing == null) return null;
                if (containsAny(text, "往前", "向前", "前移", "前挪") || containsWord(text, "forward")) {
                    return facing;
                }
                if (containsAny(text, "往后", "向后", "后移", "后退") || containsWord(text, "back")) {
                    return facing.getOpposite();
                }
                if (containsAny(text, "往左", "向左", "左移", "左挪") || containsWord(text, "left")) {
                    return facing.rotateYCounterclockwise();
                }
                if (containsAny(text, "往右", "向右", "右移", "右挪") || containsWord(text, "right")) {
                    return facing.rotateYClockwise();
                }
                return null;
            }

            public static boolean containsAny(String text, String... keys) {
                for (String key : keys) {
                    if (text.contains(key)) return true;
                }
                return false;
            }

            public static boolean containsWord(String text, String... words) {
                for (String word : words) {
                    int idx = text.indexOf(word);
                    while (idx >= 0) {
                        boolean leftOk = idx == 0 || !isAsciiLetter(text.charAt(idx - 1));
                        int end = idx + word.length();
                        boolean rightOk = end >= text.length() || !isAsciiLetter(text.charAt(end));
                        if (leftOk && rightOk) {
                            return true;
                        }
                        idx = text.indexOf(word, idx + 1);
                    }
                }
                return false;
            }

            private static boolean isAsciiLetter(char c) {
                return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
            }
        }
