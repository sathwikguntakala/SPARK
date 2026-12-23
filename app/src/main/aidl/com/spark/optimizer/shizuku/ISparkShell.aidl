package com.spark.optimizer.shizuku;

interface ISparkShell {
    /** Called by Shizuku when the service must exit. The id is fixed by Shizuku. */
    void destroy() = 16777114;
    /** Runs one allowlisted operation. Returns exit code, standard output, standard error. */
    String[] run(String op, in String[] args) = 1;
}
