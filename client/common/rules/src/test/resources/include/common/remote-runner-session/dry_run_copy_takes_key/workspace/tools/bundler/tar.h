#ifndef BUNDLER_TAR_H
#define BUNDLER_TAR_H

#include <stdio.h>

// Appends the regular file at path to out as a ustar entry called name. Returns 0, or -1 after printing the error.
int tar_add(FILE *out, const char *path, const char *name);

// Writes the two empty blocks that end an archive. Returns 0, or -1 after printing the error.
int tar_end(FILE *out);

#endif
