#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

die() { printf 'OpenSSL ABI check failed: %s\n' "$*" >&2; exit 1; }

[[ $# -eq 4 ]] || die 'Usage: bash check-openssl-abi.sh llvm-readelf python-prefix-lib candidate-lib evidence-directory'
readelf=$1
baseline=$2
candidate=$3
evidence=$4
mkdir -p -- "$evidence"

libraries=(libcrypto_python.so libssl_python.so ossl-modules/legacy.so engines-3/afalg.so
    engines-3/capi.so engines-3/loader_attic.so engines-3/padlock.so)
extensions=(python3.14/lib-dynload/_ssl.cpython-314-aarch64-linux-android.so
    python3.14/lib-dynload/_hashlib.cpython-314-aarch64-linux-android.so)
[[ -f $baseline/libpython3.14.so ]] || die 'Missing the pinned libpython dependency.'

inspect() {
    "$readelf" --wide --dynamic-table --dyn-syms --version-info "$1" > "$2"
}

exports() {
    awk '/^[[:space:]]*[0-9]+:/ && NF >= 8 && $7 != "UND" &&
         $5 ~ /^(GLOBAL|WEAK|UNIQUE)$/ && $6 ~ /^(DEFAULT|PROTECTED)$/ {
             size = ($4 ~ /^(OBJECT|TLS)$/ ? $3 : "-")
             print $8, $4, $5, $6, size
         }' "$1" | sort -u
}

# LLVM readelf lists symbol ordinals and version indexes separately. Join the
# ordinal to .gnu.version and the resulting index to .gnu.version_r's provider.
openssl_imports() {
    awk '
        function hex(value,    i, digit, result) {
            result = 0
            for (i = 1; i <= length(value); i++) {
                digit = index("0123456789abcdef", tolower(substr(value, i, 1))) - 1
                if (digit < 0) exit 1
                result = result * 16 + digit
            }
            return result
        }
        /^Version symbols section/ { versym = 1; next }
        /^Version (definition|needs) section/ { versym = 0 }
        versym && $1 ~ /^[0-9a-f]+:$/ {
            ordinal = hex(substr($1, 1, length($1) - 1))
            for (i = 2; i < NF; i += 2) {
                index_hex = $i
                sub(/h$/, "", index_hex)
                version_index[ordinal++] = hex(index_hex)
            }
        }
        $2 == "Version:" && $4 == "File:" { provider = $5 }
        $2 == "Name:" && $6 == "Version:" {
            owner[$7] = provider
            version_name[$7] = $3
        }
        $1 ~ /^[0-9]+:$/ && $7 == "UND" && $8 ~ /@OPENSSL_/ {
            imports[substr($1, 1, length($1) - 1) + 0] = $8
        }
        END {
            for (symbol in imports) {
                version = version_index[symbol]
                if (owner[version] !~ /^lib(crypto|ssl)_python\.so$/ ||
                    substr(imports[symbol], index(imports[symbol], "@") + 1) != version_name[version]) {
                    print "Unresolved OpenSSL version owner: " imports[symbol] > "/dev/stderr"
                    failed = 1
                } else {
                    print owner[version], imports[symbol]
                }
            }
            if (failed) exit 1
        }
    ' "$1" | sort -u
}

providers="$evidence/available-symbols.txt"
: > "$providers"
for library in "${libraries[@]}"; do
    name=${library##*/}
    inspect "$baseline/$library" "$evidence/baseline-$name.txt"
    inspect "$candidate/$library" "$evidence/candidate-$name.txt"
    exports "$evidence/baseline-$name.txt" > "$evidence/baseline-$name.exports"
    exports "$evidence/candidate-$name.txt" > "$evidence/candidate-$name.exports"
    [[ -s $evidence/baseline-$name.exports ]] || die "No baseline exports found in $name."
    comm -23 "$evidence/baseline-$name.exports" "$evidence/candidate-$name.exports" > "$evidence/$name.missing"
    [[ ! -s $evidence/$name.missing ]] || die "Missing exports or changed export ABI in $name. See $name.missing."
    case $name in
        libcrypto_python.so|libssl_python.so)
            awk -v provider="$name" '$1 ~ /@OPENSSL_/ { sub(/@@/, "@", $1); print provider, $1 }' \
                "$evidence/candidate-$name.exports" >> "$providers"
            ;;
    esac
done
sort -u -o "$providers" "$providers"

for extension in "${extensions[@]}"; do
    name=${extension##*/}
    inspect "$baseline/$extension" "$evidence/$name.txt"
    for needed in libcrypto_python.so libpython3.14.so; do
        grep -Fq "Shared library: [$needed]" "$evidence/$name.txt" || die "$name lacks $needed."
    done
    if [[ $name == _ssl.* ]]; then
        grep -Fq 'Shared library: [libssl_python.so]' "$evidence/$name.txt" || die "$name lacks libssl_python.so."
    fi
    openssl_imports "$evidence/$name.txt" > "$evidence/$name.requires"
    [[ -s $evidence/$name.requires ]] || die "No versioned OpenSSL imports found in $name."
done

for library in "${libraries[@]}"; do
    name=${library##*/}
    openssl_imports "$evidence/candidate-$name.txt" > "$evidence/$name.requires"
done
sort -u "$evidence"/*.requires > "$evidence/required-symbols.txt"
comm -23 "$evidence/required-symbols.txt" "$providers" > "$evidence/unresolved-symbols.txt"
[[ ! -s $evidence/unresolved-symbols.txt ]] || die 'OpenSSL imports do not resolve to the recorded provider and version.'
printf 'Baseline exports and %s provider-qualified versioned requirements verified.\n' \
    "$(wc -l < "$evidence/required-symbols.txt")"
