package io.github.dylantopic.langmod.core.talk;

import java.util.List;

/**
 * A question about what the player is doing, and the answer to say out loud, in the language
 * being learned (made by {@link ActivityQuizzes#quiz}).
 *
 * @param detail what the activity was about ({@code diamond}, {@code zombie}, {@code horse}), or empty
 * @param question what is asked, with its English translation
 * @param answer what to say, with its English translation
 * @param keyWords the words an answer must have; everything else may differ
 */
public record Quiz(Activity activity, String detail, Phrase question, Phrase answer, List<KeyWord> keyWords) {
	/**
	 * A word the answer needs, in any of the forms that mean the same here.
	 *
	 * @param shown the word as it is in the answer (what a wrong answer is told is missing)
	 * @param forms the forms that count: "gathering", "collecting", "chopping"...; in Korean, stems
	 *     looked for in what was said with the spaces taken out ("모으", "모아")
	 */
	public record KeyWord(String shown, List<String> forms) {
	}
}
