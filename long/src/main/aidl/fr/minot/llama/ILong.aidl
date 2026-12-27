package fr.minot.llama;

/** Moteur long, dans son propre processus. Les gros textes passent par morceaux : Binder limite chaque échange à 1 Mo. */
interface ILong {
    int pid();
    String start(String crash, boolean gpu);
    long open(String file, String scout, int tokens, boolean gpu, boolean repack, int threads);
    void resize(long handle, String file, String scout, int tokens, boolean gpu, int threads);
    long fork(long handle, int tokens, boolean gpu, int threads);
    void close(long handle);
    int used(long handle);
    int size(long handle);
    void text(in byte[] part);
    int count(long handle, boolean special);
    int[] take(int from, int count);
    int read(long handle, in int[] tokens);
    int image(long handle, String eyes, int threads);
    byte[] next(long handle, boolean greedy);
    void tune(long handle, int threads, boolean guessing);
    long[] luck(long handle);
    int mark(long handle);
    void forget(long handle, int mark);
    boolean back(long handle, int mark, int position);
    void clear(long handle);
}
