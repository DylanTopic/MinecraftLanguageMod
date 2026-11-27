package io.github.dylantopic.langmod.core.talk;

import java.util.List;

/**
 * Whether what the player said answers a {@link Quiz}.
 *
 * @param missing the key words that were not heard, as they are in the answer
 */
public record QuizCheck(boolean correct, List<String> missing) {
}
