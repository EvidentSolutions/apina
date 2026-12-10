package fi.evident.apina.spring.testclasses;

/** A plain Java class carries no Kotlin metadata, so it has no notion of a "default" at all. */
@SuppressWarnings("unused")
public class ClassWithDefaultValueInJava {

    public String title = "Engineer";

    public String getTitle() {
        return title;
    }
}
