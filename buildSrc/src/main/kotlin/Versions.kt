import org.gradle.api.Project

const val CompileSdkVersion = 37
const val CompileSdkMinorVersion = 1
const val MinSdkVersion = 28
const val TargetSdkVersion = 37
private const val DefaultVersionName = "1.1.5"
fun Project.computeVersionName(): String = DefaultVersionName
