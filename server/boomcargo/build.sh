# Usage: build.sh SERVER_DIR (a NeoForge 21.1.268 server with libraries)
set -e
D=$(cd "$(dirname "$0")" && pwd); S=$1; N=$S/libraries/net/neoforged/neoforge/21.1.268; T=$(mktemp -d)
CP=$N/neoforge-21.1.268-server.jar:$N/neoforge-21.1.268-universal.jar:$(find $S/libraries -name '*.jar' | grep -v 'net/minecraft/server\|neoforge/21' | tr '\n' ':')$(ls $S/libraries/net/minecraft/server/1.21.1-*/*srg.jar)
javac -encoding UTF-8 --release 21 -proc:none -nowarn -cp "$CP" -d $T $(find $D/src -name '*.java')
cp -r $D/res/. $T/; jar cf $D/boomcargo-1.0.0.jar -C $T .
