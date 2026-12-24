# Open source: nothing to hide, and crash details point at real lines
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Started from outside, by its name
-keep class io.github.eugeniusz_gienek.kinopen.MakeDefault {
    public static void main(java.lang.String[]);
}
