package src;

final class WordleScorer {
    private WordleScorer() {
    }

    static String feedback(String answer, String guess) {
        if (answer == null || guess == null || answer.length() != guess.length())
            throw new IllegalArgumentException("Answer and guess must have the same length.");

        char[] hints = new char[answer.length()];
        char[] remainingLetters = answer.toCharArray();
        for (int index = 0; index < answer.length(); index++) {
            if (answer.charAt(index) == guess.charAt(index)) {
                hints[index] = '+';
                remainingLetters[index] = '\0';
            }
        }
        for (int index = 0; index < answer.length(); index++) {
            if (hints[index] == '+')
                continue;
            int match = -1;
            for (int answerIndex = 0; answerIndex < remainingLetters.length; answerIndex++) {
                if (remainingLetters[answerIndex] == guess.charAt(index)) {
                    match = answerIndex;
                    break;
                }
            }
            if (match >= 0) {
                hints[index] = '?';
                remainingLetters[match] = '\0';
            } else {
                hints[index] = 'X';
            }
        }

        StringBuilder formatted = new StringBuilder();
        for (char hint : hints)
            formatted.append(hint).append("  ");
        return formatted.toString();
    }
}
