#!/bin/sh
sleep {{seconds}}
printf 'order,amount\n1001,40.50\n1002,19.25\n1003,112.00\n' > out/.orders.part
mv out/.orders.part out/orders.csv
