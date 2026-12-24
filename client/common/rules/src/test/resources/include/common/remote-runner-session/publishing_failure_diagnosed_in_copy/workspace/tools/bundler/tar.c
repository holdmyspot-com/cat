#include "tar.h"

#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#define BLOCK 512

static void octal(char *field, size_t size, unsigned long long value)
{
	snprintf(field, size, "%0*llo", (int) size - 1, value);
}

int tar_add(FILE *out, const char *path, const char *name)
{
	struct stat status;
	if (stat(path, &status) != 0 || !S_ISREG(status.st_mode))
	{
		fprintf(stderr, "bundler: not a regular file: %s\n", path);
		return -1;
	}
	char header[BLOCK] = {0};
	if (strlen(name) >= 100)
	{
		fprintf(stderr, "bundler: name too long: %s\n", name);
		return -1;
	}
	memcpy(header, name, strlen(name));
	octal(header + 100, 8, status.st_mode & 0777);
	octal(header + 108, 8, 0);
	octal(header + 116, 8, 0);
	octal(header + 124, 12, (unsigned long long) status.st_size);
	octal(header + 136, 12, (unsigned long long) status.st_mtime);
	memset(header + 148, ' ', 8);
	header[156] = '0';
	memcpy(header + 257, "ustar", 6);
	memcpy(header + 263, "00", 2);
	unsigned int checksum = 0;
	for (int i = 0; i < BLOCK; ++i)
		checksum += (unsigned char) header[i];
	snprintf(header + 148, 8, "%06o", checksum);

	FILE *in = fopen(path, "rb");
	if (in == NULL)
	{
		perror(path);
		return -1;
	}
	int result = fwrite(header, 1, BLOCK, out) == BLOCK ? 0 : -1;
	char block[BLOCK];
	size_t read;
	while (result == 0 && (read = fread(block, 1, BLOCK, in)) > 0)
	{
		memset(block + read, 0, BLOCK - read);
		if (fwrite(block, 1, BLOCK, out) != BLOCK)
			result = -1;
	}
	if (ferror(in) || result != 0)
	{
		perror(path);
		result = -1;
	}
	fclose(in);
	return result;
}

int tar_end(FILE *out)
{
	static const char zero[2 * BLOCK];
	if (fwrite(zero, 1, sizeof(zero), out) != sizeof(zero))
	{
		perror("bundler");
		return -1;
	}
	return 0;
}
