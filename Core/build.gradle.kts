plugins { `java-library` }

val gdxVersion = BuildDependencies.GDX_VERSION

dependencies {
    api(BuildDependencies.framework(project, "API"))
    api("com.badlogicgames.gdx:gdx:$gdxVersion")
    api("com.badlogicgames.gdx:gdx-freetype:$gdxVersion")
}
