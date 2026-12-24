#include "src/sksl/SkSLCompiler.h"
#include "src/sksl/SkSLProgramKind.h"
#include "src/sksl/SkSLProgramSettings.h"
#include "src/sksl/ir/SkSLFunctionDeclaration.h"
#include "src/sksl/ir/SkSLProgram.h"

#include <cstdarg>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string_view>

void SkDebugf(const char format[], ...) {
    va_list args;
    va_start(args, format);
    vfprintf(stderr, format, args);
    va_end(args);
}

int main(int argc, char** argv) {
    bool es3 = false;
    int firstFile = 1;
    if (argc > 1 && std::string_view(argv[1]) == "--es3") {
        es3 = true;
        firstFile = 2;
    }
    if (firstFile >= argc) {
        std::cerr << "usage: sksl_check [--es3] shader.sksl [... ]\n";
        return 2;
    }

    int failures = 0;
    for (int i = firstFile; i < argc; ++i) {
        std::ifstream in(argv[i]);
        if (!in) {
            std::cout << "ERR " << argv[i] << "\nfile could not be opened\n";
            ++failures;
            continue;
        }
        std::stringstream text;
        text << in.rdbuf();
        SkSL::Compiler compiler;
        SkSL::ProgramSettings settings;
        settings.fInlineThreshold = 0;
        settings.fOptimize = true;
        // Default mode matches SkRuntimeEffect::Options{} used by the app (ES2/100).
        // --es3 opts into the same maximum version used by SkRuntimeEffectPriv::ES3Options().
        settings.fMaxVersionAllowed = es3 ? SkSL::Version::k300 : SkSL::Version::k100;
        settings.fUseMemoryPool = false;
        auto program = compiler.convertProgram(SkSL::ProgramKind::kRuntimeShader, text.str(), settings);
        if (program && !program->getFunction("main")) {
            std::cout << "ERR " << argv[i] << "\nmissing 'main' function\n";
            ++failures;
        } else if (!program) {
            std::cout << "ERR " << argv[i] << "\n" << compiler.errorText() << "\n";
            ++failures;
        } else {
            std::cout << "OK " << argv[i] << "\n";
        }
    }
    return failures ? 1 : 0;
}
