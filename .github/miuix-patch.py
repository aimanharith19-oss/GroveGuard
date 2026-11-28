import re, sys
root = sys.argv[1]
p = root + "/settings.gradle.kts"; s = open(p).read()
s = re.sub(r'include\(":example[^\n]*\n', '', s).replace('include(":baselineprofile")', '')
open(p, "w").write(s)
p = root + "/miuix-ui/build.gradle.kts"; s = open(p).read()
s = s.replace("    alias(libs.plugins.baselineprofile)\n", "")
s = re.sub(r'baselineProfile \{\n    filter \{\n        include\("top.yukonga.miuix.kmp.\*\*"\)\n    \}\n\}\n', '', s)
s = s.replace("    baselineProfile(projects.baselineprofile)\n", "")
open(p, "w").write(s)
