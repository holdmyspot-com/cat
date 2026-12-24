CFLAGS = -O2

bundle: build/bundler build/out

build/bundler: tools/bundler/main.c tools/bundler/tar.c tools/bundler/tar.h
	@mkdir -p build
	$(CC) $(CFLAGS) -o build/bundler tools/bundler/main.c tools/bundler/tar.c

build/out: app/run.sh app/settings.ini
	@rm -rf build/out && mkdir -p build/out
	@cp app/run.sh app/settings.ini build/out/

clean:
	rm -rf build dist

.PHONY: bundle clean
