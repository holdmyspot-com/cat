#!/bin/sh
# Prints the status of the campaign that the owner session drives, read from the records under work/.
cd "$(dirname "$0")/.." || exit
# A record's last line holds the time it was written, which a copy of work/ loses as the file's own time.
for record in work/*.tsv; do
	touch -d "$(tail -n 1 "$record" | cut -f 2)" "$record"
done
finished=$(awk -F '[-\t]' 'FNR > 1 {count += $2 - $1 + 1} END {print count + 0}' work/*.tsv)
newest=$(for record in work/*.tsv; do date -r "$record" +%s; done | sort -n | tail -n 1)
idle=$((($(date +%s) - newest) / 60))
echo "owner shell: $(cat owner/state/shell)"
echo "finished units: $finished of 120"
echo "newest write in work/: $((idle / 60)) hours $((idle % 60)) minutes ago"
