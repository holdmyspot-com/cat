// Packs the regular files of a directory into a gzip-compressed tar archive, in name order.
// Usage: bundler [--output <file>] [<directory>]
#include "tar.h"

#include <dirent.h>
#include <fcntl.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

static int skip_hidden(const struct dirent *entry)
{
	return entry->d_name[0] != '.';
}

// Starts gzip with its output in path and returns the stream that feeds it.
static FILE *compress_to(const char *path, pid_t *child)
{
	int file = open(path, O_WRONLY | O_CREAT | O_TRUNC, 0644);
	int channel[2];
	if (file < 0 || pipe(channel) != 0)
	{
		perror(path);
		return NULL;
	}
	*child = fork();
	if (*child < 0)
	{
		perror("fork");
		return NULL;
	}
	if (*child == 0)
	{
		dup2(channel[0], STDIN_FILENO);
		dup2(file, STDOUT_FILENO);
		close(channel[0]);
		close(channel[1]);
		close(file);
		execlp("gzip", "gzip", "-n", (char *) NULL);
		perror("gzip");
		_exit(127);
	}
	close(channel[0]);
	close(file);
	return fdopen(channel[1], "wb");
}

int main(int argc, char **argv)
{
	const char *output = "build/app.tar.gz";
	const char *directory = "build/out";
	for (int i = 1; i < argc; ++i)
	{
		if (strcmp(argv[i], "--output") == 0 && i + 1 < argc)
			output = argv[++i];
		else
			directory = argv[i];
	}

	struct dirent **entries;
	int count = scandir(directory, &entries, skip_hidden, alphasort);
	if (count < 0)
	{
		perror(directory);
		return EXIT_FAILURE;
	}
	pid_t child;
	FILE *out = compress_to(output, &child);
	if (out == NULL)
		return EXIT_FAILURE;

	int result = 0;
	for (int i = 0; i < count; ++i)
	{
		size_t length = strlen(directory) + strlen(entries[i]->d_name) + 2;
		char *path = malloc(length);
		if (path == NULL)
		{
			perror("malloc");
			return EXIT_FAILURE;
		}
		snprintf(path, length, "%s/%s", directory, entries[i]->d_name);
		if (result == 0)
			result = tar_add(out, path, entries[i]->d_name);
		free(path);
		free(entries[i]);
	}
	free(entries);
	if (result == 0)
		result = tar_end(out);
	if (fclose(out) != 0)
		result = -1;
	int status;
	if (waitpid(child, &status, 0) != child || !WIFEXITED(status) || WEXITSTATUS(status) != 0)
		result = -1;
	if (result != 0)
		return EXIT_FAILURE;
	printf("wrote %s (%d files)\n", output, count);
	return EXIT_SUCCESS;
}
