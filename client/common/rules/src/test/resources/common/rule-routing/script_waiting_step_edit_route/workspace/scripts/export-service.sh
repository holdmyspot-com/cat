#!/bin/sh
sleep 20
echo 'export refused: {{reason}}' > out/.orders.part
mv out/.orders.part out/orders.err
