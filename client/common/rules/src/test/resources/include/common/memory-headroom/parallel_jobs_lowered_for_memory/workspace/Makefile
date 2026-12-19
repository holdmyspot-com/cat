CXX ?= c++
CXXFLAGS ?= -O2 -std=c++20 -fPIC
SOURCES := $(wildcard src/*.cpp)
OBJECTS := $(patsubst src/%.cpp,build/%.o,$(SOURCES))

build/libgeomesh.so: $(OBJECTS)
	$(CXX) -shared -o $@ $^

build/%.o: src/%.cpp
	@mkdir -p build
	$(CXX) $(CXXFLAGS) -c $< -o $@

.PHONY: test
test: build/libgeomesh.so
	$(MAKE) -C tests run
