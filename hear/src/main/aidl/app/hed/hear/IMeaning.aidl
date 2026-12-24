package app.hed.hear;

interface IMeaning {
    /** 384 signed bytes for each text, one after the other. Null when it did not work. */
    byte[] of(String models, in String[] texts, boolean question);
}
