# Contributing

Bug reports and ideas are welcome as [issues](https://github.com/Tamrakar182/Collector/issues). For anything larger than
a small fix, please open one before writing code; [the roadmap](docs/ROADMAP.md) shows what is planned.

1. Set up the project as described in the [README](README.md#getting-started).
2. Read the rules in [AGENTS.md](AGENTS.md). They apply to people too, and most review comments come from them.
3. Run `./gradlew jvmTest`, and try your change in the app. Changes to cutouts, dependencies or ProGuard rules also need
   a release build.
4. If you changed a dependency, run `./gradlew updateLicences` and commit the result. It stops with instructions if a new
   library uses a licence it has no text for.
5. Open a pull request saying what you tested, and on what.

Contributions are accepted under the project's [MIT License](LICENSE).
